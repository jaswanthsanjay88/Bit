package com.bit.api

import com.bit.agent.harness.context.ContextEstimator
import com.bit.agent.harness.tools.AskUserTool
import com.bit.api.free.FreeModelCatalog
import com.bit.api.free.FreeModelDefinition
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPricesAndContextEstimatorTest {

    @Test
    fun modelPrices_freeAndLocalZeroCost_paidUsesRatesWithCache() {
        assertEquals(0.0, ModelPrices.estimate("kilo-auto/free", 100_000, 10_000), 1e-9)
        assertEquals(0.0, ModelPrices.estimate("nvidia/nemotron-3.5-super-vl:free", 50_000, 5_000), 1e-9)
        assertEquals(0.0, ModelPrices.estimate("qwen2.5-7b-q4_k_m", 50_000, 5_000, isLocal = true), 1e-9)

        // claude-sonnet-4: $3/M input (0.1x cache read = $0.30/M), $15/M output
        val paid = ModelPrices.estimate(
            model = "claude-sonnet-4",
            totalInputTokens = 1_000_000L,
            outputTokens = 100_000L,
            cachedTokens = 500_000L
        )
        // 500k fresh * $3/M ($1.50) + 500k cached * $0.30/M ($0.15) + 100k out * $15/M ($1.50) = $3.15
        assertEquals(3.15, paid, 1e-6)
    }

    @Test
    fun contextEstimator_splitsSectionsAndLargestToolResults() {
        val sys = """
            Core identity prompt.
            <available_skills>
            ${"skill_entry ".repeat(20)}
            </available_skills>
            ## User Memory
            ${"memory_fact ".repeat(16)}
            <environment marker="abc">
            Project: BIT
            </environment>
        """.trimIndent()
        val bigToolOutput = "line\n".repeat(300)
        val msgs = listOf(
            Messages(
                msgId = "m1",
                role = Role.User,
                content = MessageContent(content = "x".repeat(400))
            ),
            Messages(
                msgId = "m2",
                role = Role.Assistant,
                content = MessageContent(content = "y".repeat(200)),
                toolChainSteps = listOf(
                    ToolChainStepData(
                        round = 1,
                        toolName = "read_file",
                        pluginName = "read_file",
                        args = "{}",
                        result = bigToolOutput,
                        executionTimeMs = 10L,
                        success = true
                    )
                )
            )
        )
        val est = ContextEstimator.estimate(
            systemPrompt = sys,
            tools = listOf(AskUserTool()),
            messages = msgs
        )
        assertTrue(est.systemTokens > 0)
        assertTrue(est.metaTokens > 0)
        assertTrue(est.toolTokens > 0)
        assertTrue(est.messageTokens >= bigToolOutput.length / 4)
        assertEquals("read_file", est.largestToolResults.first().first)
        assertEquals(bigToolOutput.length, est.largestToolResults.first().second)
    }

    @Test
    fun freeModelCatalog_filtersPreviewModelsAndLabelsAutoFree() {
        val autoDef = FreeModelCatalog.find("kilo-auto/free")
        assertEquals("Auto Free", autoDef?.modelName)
        assertFalse(FreeModelCatalog.SEED_FREE_MODELS.any { FreeModelCatalog.isPreviewModel(it.id, it.modelName) })

        val kiloJson = """
        {
          "data": [
            { "id": "dots-studio/dots-3-note-preview:free", "name": "Dots Preview (free)", "isFree": true },
            { "id": "nvidia/nemotron-3.5-super-vl:free", "name": "NVIDIA: Nemotron 3.5 Super VL (free)", "isFree": true }
          ]
        }
        """.trimIndent()
        val parsed = FreeModelCatalog.parseKiloModels(kiloJson)
        assertEquals(listOf("nvidia/nemotron-3.5-super-vl:free"), parsed.map { it.id })

        val merged = FreeModelCatalog.mergeWithSeeds(
            listOf(
                FreeModelDefinition(
                    id = "vendor/some-preview:free",
                    modelName = "Vendor: Some Preview",
                    provider = "Kilo Gateway",
                    endpoint = FreeModelCatalog.KILO_ENDPOINT,
                    contextSize = 128_000,
                    supportsThinking = true,
                    supportsTools = true,
                    supportsImages = false,
                    rateLimitNote = "test"
                )
            )
        )
        assertFalse(merged.any { FreeModelCatalog.isPreviewModel(it.id, it.modelName) })
    }
}
