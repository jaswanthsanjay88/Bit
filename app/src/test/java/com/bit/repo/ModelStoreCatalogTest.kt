package com.bit.repo

import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ModelStoreCatalogTest {

    private fun sampleBuiltIn(): List<HuggingFaceModel> = listOf(
        HuggingFaceModel(
            id = "qwen3.5-0.8b-q4km",
            name = "Qwen 3.5 0.8B",
            description = "Built-in description",
            fileUri = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
            approximateSize = "600 MB",
            modelType = ModelType.GGUF,
            isZip = false,
            minRamGb = 4,
            sizeBytes = 629145600L
        ),
        HuggingFaceModel(
            id = "minicpm5-1b-q4km",
            name = "MiniCPM 5 1B",
            description = "Built-in MiniCPM",
            fileUri = "https://huggingface.co/openbmb/MiniCPM5-1B-GGUF/resolve/main/MiniCPM5-1B-Q4_K_M.gguf",
            approximateSize = "688 MB",
            modelType = ModelType.GGUF,
            isZip = false,
            minRamGb = 4,
            sizeBytes = 688065920L
        )
    )

    @Test
    fun `mergeCuratedCatalog adds new id from remote catalog`() {
        val remote = listOf(
            HuggingFaceModel(
                id = "new-remote-model",
                name = "New Remote Model",
                description = "Added via PR",
                fileUri = "https://example.com/new-model.gguf",
                approximateSize = "1.2 GB",
                modelType = ModelType.GGUF,
                isZip = false,
                minRamGb = 4,
                sizeBytes = 1_200_000_000L
            )
        )

        val merged = ModelStoreRepository.mergeCuratedCatalog(sampleBuiltIn(), remote)
        assertEquals(3, merged.size)
        assertEquals("new-remote-model", merged.last().id)
    }

    @Test
    fun `mergeCuratedCatalog replaces built-in entry with valid remote override of same id`() {
        val updatedQwen = HuggingFaceModel(
            id = "qwen3.5-0.8b-q4km",
            name = "Qwen 3.5 0.8B Updated",
            description = "Updated description via PR",
            fileUri = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M-v2.gguf",
            approximateSize = "610 MB",
            modelType = ModelType.GGUF,
            isZip = false,
            minRamGb = 4,
            sizeBytes = 639631360L
        )

        val merged = ModelStoreRepository.mergeCuratedCatalog(sampleBuiltIn(), listOf(updatedQwen))
        val qwen = merged.first { it.id == "qwen3.5-0.8b-q4km" }
        assertEquals("Qwen 3.5 0.8B Updated", qwen.name)
        assertEquals("Updated description via PR", qwen.description)
        assertEquals(639631360L, qwen.sizeBytes)
        assertEquals(2, merged.size)
    }

    @Test
    fun `mergeCuratedCatalog hides built-in model when remote entry has removed true`() {
        val jsonPayload = """
            {
              "version": 2,
              "models": [
                {
                  "id": "minicpm5-1b-q4km",
                  "removed": true
                }
              ]
            }
        """.trimIndent()

        val parsedRemote = ModelStoreRepository.parseCuratedJson(jsonPayload)
        val merged = ModelStoreRepository.mergeCuratedCatalog(sampleBuiltIn(), parsedRemote)
        val ids = merged.map { it.id }

        assertTrue("qwen3.5-0.8b-q4km" in ids)
        assertFalse("minicpm5-1b-q4km" in ids)
        assertEquals(1, merged.size)
    }

    @Test
    fun `mergeCuratedCatalog keeps built-in when remote entry with same id fails validation`() {
        val invalidDirectOverride = HuggingFaceModel(
            id = "qwen3.5-0.8b-q4km",
            name = "",
            description = "Invalid blank name",
            fileUri = "ftp://invalid-scheme/model.gguf",
            approximateSize = "600 MB",
            modelType = ModelType.GGUF,
            isZip = false,
            minRamGb = -1,
            sizeBytes = -50L
        )

        val mergedFromDirect = ModelStoreRepository.mergeCuratedCatalog(
            sampleBuiltIn(),
            listOf(invalidDirectOverride)
        )
        val preservedDirect = mergedFromDirect.first { it.id == "qwen3.5-0.8b-q4km" }
        assertEquals("Qwen 3.5 0.8B", preservedDirect.name)
        assertEquals("Built-in description", preservedDirect.description)

        val malformedJson = """
            {
              "version": 2,
              "models": [
                {
                  "id": "qwen3.5-0.8b-q4km",
                  "name": "Bad URL Override",
                  "url": "not-a-url",
                  "type": "GGUF",
                  "sizeBytes": 100,
                  "minRamGb": 4
                },
                {
                  "id": "minicpm5-1b-q4km",
                  "name": "Bad Type Override",
                  "url": "https://example.com/ok.gguf",
                  "type": "NOT_A_VALID_TYPE",
                  "sizeBytes": 100,
                  "minRamGb": 4
                },
                {
                  "id": "valid-after-bad",
                  "name": "Valid Model After Invalid Ones",
                  "url": "https://example.com/good.gguf",
                  "type": "GGUF",
                  "sizeBytes": 100,
                  "minRamGb": 2
                }
              ]
            }
        """.trimIndent()

        val parsed = ModelStoreRepository.parseCuratedJson(malformedJson)
        val mergedFromJson = ModelStoreRepository.mergeCuratedCatalog(sampleBuiltIn(), parsed)
        assertEquals("Qwen 3.5 0.8B", mergedFromJson.first { it.id == "qwen3.5-0.8b-q4km" }.name)
        assertEquals("MiniCPM 5 1B", mergedFromJson.first { it.id == "minicpm5-1b-q4km" }.name)
        assertTrue(mergedFromJson.any { it.id == "valid-after-bad" })
    }

    @Test
    fun `curated cache respects 24-hour TTL and preserves existing cache when fetch fails`() {
        val tempDir = createTempDirectory("curated-cache-test").toFile()
        try {
            val cacheFile = File(tempDir, "curated_models_cache.json")
            val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
            val cachedModel = HuggingFaceModel(
                id = "cached-remote-model",
                name = "Cached Remote Model",
                description = "From prior fetch",
                fileUri = "https://example.com/cached.gguf",
                approximateSize = "500 MB",
                modelType = ModelType.GGUF,
                isZip = false,
                minRamGb = 4,
                sizeBytes = 500_000_000L
            )
            val t0 = 1_700_000_000_000L
            val initialCache = ModelStoreCache(
                models = listOf(cachedModel),
                timestamp = t0,
                cacheVersion = ModelStoreCache.CURRENT_VERSION
            )
            val initialJson = json.encodeToString(initialCache)
            cacheFile.writeText(initialJson)

            // Fresh cache (< 24h) does not invoke network
            var networkCalls = 0
            val freshResult = ModelStoreRepository.refreshCuratedCatalogFromSource(
                cacheFile = cacheFile,
                builtIn = sampleBuiltIn(),
                forceRefresh = false,
                nowMs = t0 + ModelStoreCache.CURATED_CACHE_TTL_MS - 1_000L
            ) {
                networkCalls++
                emptyList()
            }
            assertEquals(0, networkCalls)
            assertEquals(listOf("cached-remote-model"), freshResult.getOrThrow().map { it.id })
            assertFalse(ModelStoreRepository.readCuratedCacheEntry(cacheFile)!!.isExpired(t0 + ModelStoreCache.CURATED_CACHE_TTL_MS - 1_000L))

            // Expired cache (>= 24h) tries network; when network fails, keeps existing cache untouched
            val expiredTime = t0 + ModelStoreCache.CURATED_CACHE_TTL_MS + 1_000L
            assertTrue(ModelStoreRepository.readCuratedCacheEntry(cacheFile)!!.isExpired(expiredTime))
            val failedRefresh = ModelStoreRepository.refreshCuratedCatalogFromSource(
                cacheFile = cacheFile,
                builtIn = sampleBuiltIn(),
                forceRefresh = false,
                nowMs = expiredTime
            ) {
                networkCalls++
                null
            }
            assertEquals(1, networkCalls)
            assertEquals(listOf("cached-remote-model"), failedRefresh.getOrThrow().map { it.id })
            assertEquals(initialJson, cacheFile.readText())

            // Subsequent successful refresh updates cache and timestamp
            val updatedRemote = cachedModel.copy(name = "Cached Remote Model v2")
            val successRefresh = ModelStoreRepository.refreshCuratedCatalogFromSource(
                cacheFile = cacheFile,
                builtIn = sampleBuiltIn(),
                forceRefresh = false,
                nowMs = expiredTime + 5_000L
            ) {
                networkCalls++
                listOf(updatedRemote)
            }
            assertEquals(2, networkCalls)
            val refreshedEntry = ModelStoreRepository.readCuratedCacheEntry(cacheFile)!!
            assertEquals(expiredTime + 5_000L, refreshedEntry.timestamp)
            assertEquals("Cached Remote Model v2", refreshedEntry.models.first { it.id == "cached-remote-model" }.name)
            assertEquals(3, successRefresh.getOrThrow().size)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
