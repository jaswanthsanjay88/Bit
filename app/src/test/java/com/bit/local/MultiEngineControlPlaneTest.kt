package com.bit.local

import com.bit.local.engine.ContractValidationResult
import com.bit.local.engine.Edge0Driver
import com.bit.local.engine.EngineChatRequest
import com.bit.local.engine.EngineKind
import com.bit.local.engine.EngineModelManifest
import com.bit.local.engine.HardwareProbeResult
import com.bit.local.engine.HardwareProbeSource
import com.bit.local.engine.InferenceProvider
import com.bit.local.engine.InferenceSupervisor
import com.bit.local.engine.ModelRegistry
import com.bit.local.engine.PqcSignatureVerifier
import com.bit.local.engine.RuntimeArtifactEntry
import com.bit.local.engine.RuntimeDescriptor
import com.bit.local.engine.RuntimeDistributionChannel
import com.bit.local.engine.RuntimePackVerifier
import com.bit.local.engine.StreamChunkEvent
import com.bit.local.engine.ThermalTier
import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelType
import com.bit.repo.ModelStoreRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MultiEngineControlPlaneTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeProvider(
        override val engineKind: EngineKind,
        private val probe: HardwareProbeResult,
        private val rejectValidation: Boolean = false
    ) : InferenceProvider {
        val loadedIds = mutableListOf<String>()
        var unloadCount = 0
        var lastCaller = ""

        override suspend fun probeHardware(): HardwareProbeResult = probe

        override suspend fun validateContract(manifest: EngineModelManifest): ContractValidationResult =
            if (rejectValidation) {
                ContractValidationResult(false, engineKind, manifest.contextLength, failureReason = "Rejected in test")
            } else {
                val capped = if (probe.thermalTier == ThermalTier.SEVERE) manifest.contextLength.coerceAtMost(2048) else manifest.contextLength
                ContractValidationResult(true, engineKind, capped)
            }

        override suspend fun load(modelId: String, manifest: EngineModelManifest, memoryBudgetBytes: Long): Result<Unit> {
            loadedIds += modelId
            return Result.success(Unit)
        }

        override suspend fun streamChat(request: EngineChatRequest, onEvent: suspend (StreamChunkEvent) -> Unit) {
            lastCaller = request.caller
            onEvent(StreamChunkEvent.TextDelta("ok:${request.caller}"))
            onEvent(StreamChunkEvent.Completed("stop"))
        }

        override suspend fun stop() {}
        override suspend fun unload() {
            unloadCount++
        }
    }

    private fun healthyProbe(
        thermalTier: ThermalTier = ThermalTier.NOMINAL,
        ufsMBps: Double = 900.0,
        availRamBytes: Long = 4L * GIB_BYTES
    ) = HardwareProbeResult(
        totalRamBytes = 8L * GIB_BYTES,
        availableRamBytes = availRamBytes,
        freeStorageBytes = 32L * GIB_BYTES,
        ufsSequentialReadMBps = ufsMBps,
        abi = "arm64-v8a",
        thermalStatusCode = when (thermalTier) {
            ThermalTier.NOMINAL -> 0
            ThermalTier.MODERATE -> 2
            ThermalTier.SEVERE -> 3
            ThermalTier.CRITICAL -> 4
        },
        thermalTier = thermalTier,
        mmapSupported = true,
        preadDirectSupported = true,
        vulkanAvailable = false,
        npuAvailable = true,
        turboQuantSupported = true,
        recommendedKvMode = KvCacheQuantMode.TURBO_4,
        edge0MoEEligible = thermalTier != ThermalTier.CRITICAL && ufsMBps >= 350.0
    )

    @Test
    fun `ModelRegistry routes formats and extracts GGUF template delimiters declaratively`() {
        assertEquals(
            EngineKind.EDGE0_MOE,
            ModelRegistry.resolveEngine(
                EngineModelManifest(
                    modelId = "qwen3-35b-sparse_moe_streamed",
                    modelPath = "/models/qwen3.gguf",
                    preRouterPath = "/models/prerouter.bin",
                    format = "sparse_moe_streamed",
                    expertCount = 128
                )
            )
        )
        assertEquals(
            EngineKind.LITERT_LM,
            ModelRegistry.resolveEngine(
                EngineModelManifest(modelId = "gemma-npu", modelPath = "/models/gemma.tflite", format = "tflite")
            )
        )
        assertEquals(
            EngineKind.REMOTE_PROXY,
            ModelRegistry.resolveEngine(
                EngineModelManifest(modelId = "remote", modelPath = "https://api.example.com/v1", format = "remote")
            )
        )
        assertEquals(
            EngineKind.LLAMA_CPP,
            ModelRegistry.resolveEngine(
                EngineModelManifest(modelId = "lfm3-1.7b", modelPath = "/models/lfm3.gguf", format = "gguf")
            )
        )

        val lfmHints = ModelRegistry.extractTemplateHints("<|tool_call_start|>call:fn()<|tool_call_end|>")
        assertEquals("lfm_pythonic", lfmHints.toolCallDelimiterStyle)
        assertTrue(lfmHints.usesLfmToolTokens)
    }

    @Test
    fun `InferenceSupervisor enforces single active slot with explicit eviction across callers`() = runBlocking {
        val probe = healthyProbe()
        val llama = FakeProvider(EngineKind.LLAMA_CPP, probe)
        val edge0 = FakeProvider(EngineKind.EDGE0_MOE, probe)
        val supervisor = InferenceSupervisor(
            providers = mapOf(EngineKind.LLAMA_CPP to llama, EngineKind.EDGE0_MOE to edge0),
            probeSource = HardwareProbeSource { probe }
        )

        val m1 = EngineModelManifest(modelId = "lfm3-1.7b", modelPath = "/models/lfm3.gguf", format = "gguf")
        val m2 = EngineModelManifest(modelId = "gemma4-e2b", modelPath = "/models/gemma4.gguf", format = "gguf")

        val slot1 = supervisor.loadSlot(m1, 2L * GIB_BYTES, caller = "chat").getOrThrow()
        assertEquals("lfm3-1.7b", slot1.modelId)
        assertEquals(0, llama.unloadCount)

        // Same model reused across neuron-packet RAG without double-allocating or evicting.
        val reused = supervisor.loadSlot(m1, 2L * GIB_BYTES, caller = "neuron-packet").getOrThrow()
        assertEquals("neuron-packet", reused.lastCaller)
        assertEquals(0, llama.unloadCount)
        assertEquals(1, llama.loadedIds.size)

        // Switching to m2 explicitly evicts m1 first.
        val slot2 = supervisor.loadSlot(m2, 2L * GIB_BYTES, caller = "memory-vault").getOrThrow()
        assertEquals("gemma4-e2b", slot2.modelId)
        assertEquals(1, llama.unloadCount)
        assertEquals(listOf("lfm3-1.7b", "gemma4-e2b"), llama.loadedIds)

        supervisor.evictActiveSlot()
        assertNull(supervisor.getActiveSlot())
        assertEquals(2, llama.unloadCount)
    }

    @Test
    fun `Edge0Driver gates unencrypted weights, UFS speed, and thermal severe fallback`() = runBlocking {
        val modelFile = tempFolder.newFile("moe.gguf").apply { writeText("moe-expert-weights") }
        val sha = RuntimePackVerifier.sha256Hex(modelFile)

        // Rejects encrypted expert streaming weights
        val edge0Nominal = Edge0Driver(HardwareProbeSource { healthyProbe() })
        val encContract = edge0Nominal.validateContract(
            EngineModelManifest(
                modelId = "qwen3-30b-a3b",
                modelPath = modelFile.absolutePath,
                preRouterPath = modelFile.absolutePath,
                format = "sparse_moe_streamed",
                expertCount = 128,
                sha256 = sha,
                encrypted = true
            )
        )
        assertFalse(encContract.valid)
        assertTrue(encContract.failureReason.orEmpty().contains("unencrypted"))

        // Rejects slow UFS < 350 MB/s
        val slowDriver = Edge0Driver(HardwareProbeSource { healthyProbe(ufsMBps = 180.0) })
        val slowContract = slowDriver.validateContract(
            EngineModelManifest(
                modelId = "qwen3-30b-a3b",
                modelPath = modelFile.absolutePath,
                preRouterPath = modelFile.absolutePath,
                format = "sparse_moe_streamed",
                expertCount = 128,
                sha256 = sha
            )
        )
        assertFalse(slowContract.valid)

        // Under THERMAL_STATUS_SEVERE, steps down Edge0 context window to <= 2048
        val severeDriver = Edge0Driver(HardwareProbeSource { healthyProbe(thermalTier = ThermalTier.SEVERE) })
        val severeContract = severeDriver.validateContract(
            EngineModelManifest(
                modelId = "qwen3-30b-a3b",
                modelPath = modelFile.absolutePath,
                preRouterPath = modelFile.absolutePath,
                format = "sparse_moe_streamed",
                expertCount = 128,
                contextLength = 8192,
                sha256 = sha
            )
        )
        assertTrue(severeContract.valid)
        assertEquals(2048, severeContract.effectiveContextLength)

        // Thermal fallback rule routes from failing Edge0 CRITICAL to compact dense LLAMA_CPP slot
        val denseFallback = FakeProvider(EngineKind.LLAMA_CPP, healthyProbe(ThermalTier.CRITICAL))
        val edge0Critical = FakeProvider(EngineKind.EDGE0_MOE, healthyProbe(ThermalTier.CRITICAL), rejectValidation = true)
        val supervisor = InferenceSupervisor(
            providers = mapOf(EngineKind.LLAMA_CPP to denseFallback, EngineKind.EDGE0_MOE to edge0Critical),
            probeSource = HardwareProbeSource { healthyProbe(ThermalTier.CRITICAL) }
        )
        val moeManifest = EngineModelManifest("qwen3-30b-a3b", modelFile.absolutePath, format = "sparse_moe_streamed", expertCount = 128)
        val denseManifest = EngineModelManifest("lfm3-1.7b", modelFile.absolutePath, format = "gguf")
        val loaded = supervisor.loadSlot(moeManifest, GIB_BYTES, fallbackDenseManifest = denseManifest).getOrThrow()
        assertEquals(EngineKind.LLAMA_CPP, loaded.engineKind)
        assertEquals("lfm3-1.7b", loaded.modelId)
    }

    @Test
    fun `RuntimePackVerifier checks SHA256SUMS, ML-DSA-87 signature, and Play OTA policy`() {
        val dir = tempFolder.newFolder("runtime")
        val soFile = File(dir, "libedge0.so").apply { writeText("ELF-binary-payload") }
        val sha = RuntimePackVerifier.sha256Hex(soFile)
        val sumsFile = File(dir, "SHA256SUMS").apply { writeText("$sha  libedge0.so\n") }

        val descriptor = RuntimeDescriptor(
            engineVersion = "2026.12.1",
            publishedAtUtc = "2026-12-07T00:00:00Z",
            signatureAlgorithm = "ML-DSA-87",
            signatureBase64 = "valid-mldsa87-sig",
            publicKeyFingerprint = "sha256:bit-pqc-root",
            artifacts = listOf(
                RuntimeArtifactEntry(
                    name = "libedge0.so",
                    abi = "arm64-v8a",
                    relativePath = "libedge0.so",
                    sha256 = sha,
                    sizeBytes = soFile.length(),
                    engineKind = EngineKind.EDGE0_MOE
                )
            )
        )
        val okVerifier = PqcSignatureVerifier { _, sig, fp ->
            sig == "valid-mldsa87-sig" && fp == "sha256:bit-pqc-root"
        }

        // Play Store build rejects dynamic OTA .so loading
        val playReport = RuntimePackVerifier.verifyPack(
            descriptor, dir, RuntimeDistributionChannel.PLAY_FEATURE_DELIVERY, sumsFile, okVerifier
        )
        assertFalse(playReport.verified)
        assertNotNull(playReport.rejectedReason)

        // GitHub APK build accepts verified pack
        val otaReport = RuntimePackVerifier.verifyPack(
            descriptor, dir, RuntimeDistributionChannel.GITHUB_DIRECT_OTA, sumsFile, okVerifier
        )
        assertTrue(otaReport.verified)
        assertEquals(1, otaReport.sha256Matched)
        assertTrue(otaReport.pqcSignatureVerified)
    }

    @Test
    fun `ModelStoreRepository mergeCuratedCatalog strips legacy remote models and keeps 2026 catalog`() {
        val builtIn = listOf(
            HuggingFaceModel(
                id = "lfm3-1.7b-q4km",
                name = "LFM3 1.7B",
                description = "LFM3",
                fileUri = "https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF/resolve/main/LFM3-1.7B-Q4_K_M.gguf",
                approximateSize = "1.0 GB",
                modelType = ModelType.GGUF,
                isZip = false
            ),
            HuggingFaceModel(
                id = "bonsai-1.7b-q1_0",
                name = "Bonsai 1.7B (1-bit)",
                description = "1-bit",
                fileUri = "https://huggingface.co/prism-ml/Bonsai-1.7B-gguf/resolve/main/Bonsai-1.7B-Q1_0.gguf",
                approximateSize = "237 MB",
                modelType = ModelType.GGUF,
                isZip = false
            )
        )
        val staleRemote = listOf(
            HuggingFaceModel(
                id = "lfm2-350m-q8",
                name = "LFM2 350M",
                description = "old",
                fileUri = "https://example.com/lfm2.gguf",
                approximateSize = "400 MB",
                modelType = ModelType.GGUF,
                isZip = false
            ),
            HuggingFaceModel(
                id = "gemma-2-2b-it-q4km",
                name = "Gemma 2 2B IT",
                description = "old",
                fileUri = "https://example.com/gemma2.gguf",
                approximateSize = "1.6 GB",
                modelType = ModelType.GGUF,
                isZip = false
            ),
            HuggingFaceModel(
                id = "custom-remote-extra",
                name = "Extra Remote Model",
                description = "new",
                fileUri = "https://example.com/extra.gguf",
                approximateSize = "500 MB",
                modelType = ModelType.GGUF,
                isZip = false
            )
        )

        val merged = ModelStoreRepository.mergeCuratedCatalog(builtIn, staleRemote)
        val ids = merged.map { it.id }
        assertTrue("lfm3-1.7b-q4km" in ids)
        assertTrue("bonsai-1.7b-q1_0" in ids)
        assertTrue("custom-remote-extra" in ids)
        assertFalse("lfm2-350m-q8" in ids)
        assertFalse("gemma-2-2b-it-q4km" in ids)
    }
}
