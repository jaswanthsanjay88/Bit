package com.bit.api.free

import org.junit.Assert.*
import org.junit.Test

class FreeModelCatalogTest {

    @Test
    fun testParseKiloModels_filtersFreeModelsAndExtractsCapabilities() {
        val json = """
        {
          "data": [
            {
              "id": "kilo-auto/free",
              "name": "Auto Free",
              "context_length": 256000,
              "supported_parameters": ["tools", "reasoning"],
              "pricing": {"prompt": "0", "completion": "0"},
              "isFree": true
            },
            {
              "id": "nvidia/nemotron-3.5-super-vl:free",
              "name": "NVIDIA: Nemotron 3.5 Super VL (free)",
              "context_length": 1000000,
              "supported_parameters": ["tools", "reasoning"],
              "architecture": {
                "input_modalities": ["text", "image", "video"]
              },
              "isFree": true
            },
            {
              "id": "openai/gpt-4o",
              "name": "OpenAI: GPT-4o",
              "context_length": 128000,
              "pricing": {"prompt": "0.000005", "completion": "0.000015"},
              "isFree": false
            },
            {
              "id": "deepseek/deepseek-r1:free",
              "name": "DeepSeek: R1 (free)",
              "context_length": 131072,
              "supported_parameters": ["tools", "reasoning"],
              "isFree": true
            }
          ]
        }
        """.trimIndent()

        val parsed = FreeModelCatalog.parseKiloModels(json)
        assertEquals(3, parsed.size)

        val nemotron = parsed.find { it.id == "nvidia/nemotron-3.5-super-vl:free" }
        assertNotNull(nemotron)
        assertEquals(1_000_000, nemotron!!.contextSize)
        assertTrue(nemotron.supportsTools)
        assertTrue(nemotron.supportsThinking)
        assertTrue(nemotron.supportsImages)

        val paidModel = parsed.find { it.id == "openai/gpt-4o" }
        assertNull(paidModel)

        val deepseek = parsed.find { it.id == "deepseek/deepseek-r1:free" }
        assertNotNull(deepseek)
        assertEquals(131_072, deepseek!!.contextSize)
    }

    @Test
    fun testMergeWithSeeds_preservesRoutersAndExternalSeeds() {
        val remoteModels = listOf(
            FreeModelDefinition(
                id = "nvidia/nemotron-3.5-super-vl:free",
                modelName = "NVIDIA: Nemotron 3.5 Super VL (free)",
                provider = "Kilo Gateway",
                endpoint = FreeModelCatalog.KILO_ENDPOINT,
                contextSize = 1_000_000,
                supportsThinking = true,
                supportsTools = true,
                supportsImages = true,
                rateLimitNote = "Kilo · ~200 req/hour per IP"
            ),
            FreeModelDefinition(
                id = "brand-new-org/brand-new-model:free",
                modelName = "Brand New Free Model",
                provider = "Kilo Gateway",
                endpoint = FreeModelCatalog.KILO_ENDPOINT,
                contextSize = 512_000,
                supportsThinking = true,
                supportsTools = true,
                supportsImages = false,
                rateLimitNote = "Kilo · ~200 req/hour per IP"
            )
        )

        val merged = FreeModelCatalog.mergeWithSeeds(remoteModels)

        // Must contain router at top
        assertTrue(merged.any { it.id == "openrouter/free" })
        assertTrue(merged.any { it.id == "kilo-auto/free" })

        // Must contain new model
        assertTrue(merged.any { it.id == "brand-new-org/brand-new-model:free" })

        // Must preserve non-Kilo seed models like pollinations
        assertTrue(merged.any { it.id == "openai-fast" })
    }

    @Test
    fun testFind_synthesizesUnknownFreeModelOnTheFly() {
        val unknownModelId = "meta-llama/future-llama-4-scout:free"

        val found = FreeModelCatalog.find(unknownModelId)
        assertNotNull(found)
        assertEquals(unknownModelId, found!!.id)
        assertEquals("Kilo Gateway", found.provider)
        assertTrue(found.supportsTools)
        assertTrue(found.supportsThinking)

        // Must now be present in ALL_FREE_MODELS
        assertTrue(FreeModelCatalog.ALL_FREE_MODELS.any { it.id == unknownModelId })
    }

    @Test
    fun testToModelAndConfig_generatesConsistentPayloads() {
        val def = FreeModelDefinition(
            id = "qwen/qwen-2.5-coder-32b-instruct:free",
            modelName = "Qwen 2.5 Coder 32B (free)",
            provider = "Kilo Gateway",
            endpoint = FreeModelCatalog.KILO_ENDPOINT,
            contextSize = 262_144,
            supportsThinking = true,
            supportsTools = true,
            supportsImages = false,
            rateLimitNote = "Kilo · ~200 req/hour per IP"
        )

        val model = FreeModelCatalog.toModel(def)
        assertEquals("free-qwen-qwen-2.5-coder-32b-instruct-free", model.id)
        assertEquals("Qwen 2.5 Coder 32B (free)", model.modelName)
        assertEquals(FreeModelCatalog.KILO_ENDPOINT, model.modelPath)

        val config = FreeModelCatalog.toModelConfig(def)
        assertEquals("free-qwen-qwen-2.5-coder-32b-instruct-free", config.modelId)
        val loadingJson = org.json.JSONObject(config.modelLoadingParams!!)
        assertEquals(def.id, loadingJson.getString("model"))
        assertEquals(FreeModelCatalog.KILO_ENDPOINT, loadingJson.getString("endpoint"))
        assertEquals(262_144, loadingJson.getInt("contextSize"))
    }
}
