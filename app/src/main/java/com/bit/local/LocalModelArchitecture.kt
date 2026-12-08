package com.bit.local

import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

const val GIB_BYTES = 1_073_741_824L

/**
 * KV-cache quantization modes inspired by Atomic-Chat (`turbo3`/`turbo4` WHT-compressed KV)
 * and GGML quantized KV cache formats (`Q8_0`, `Q4_0`, `Q4_1`, `F16`).
 */
@Serializable
enum class KvCacheQuantMode(
    val ggmlTypeCode: Int,
    val ggmlTypeName: String,
    val kvMemoryRatio: Double,
    val label: String
) {
    AUTO(9, "q8_0", 0.55, "Auto (Q8_0)"),
    F16(1, "f16", 1.0, "FP16 (Uncompressed)"),
    Q8_0(9, "q8_0", 0.55, "Q8_0 (Balanced)"),
    Q4_0(2, "q4_0", 0.30, "Q4_0 (Compact)"),
    Q4_1(3, "q4_1", 0.32, "Q4_1"),
    TURBO_4(2, "q4_0", 0.27, "TurboQuant 4-bit KV"),
    TURBO_3(2, "q4_0", 0.21, "TurboQuant 3-bit KV");

    companion object {
        fun fromString(value: String?): KvCacheQuantMode = entries.firstOrNull {
            it.name.equals(value?.trim(), ignoreCase = true)
        } ?: AUTO
    }
}

@Serializable
enum class LocalBackendPreference(val label: String) {
    AUTO("Auto (Best Available)"),
    CPU("CPU Only (KleidiAI/NEON)"),
    GPU_VULKAN("GPU (Vulkan)"),
    NPU_QNN("NPU (Qualcomm QNN)"),
    BITNET_LUT("BitNet 1.58-bit LUT");

    companion object {
        fun fromString(value: String?): LocalBackendPreference = entries.firstOrNull {
            it.name.equals(value?.trim(), ignoreCase = true)
        } ?: AUTO
    }
}

/** Runtime hardware acceleration & fallback policy (AndroidHarness style). */
object LocalAccelerationPolicy {
    fun shouldUseGpu(
        experimentalGpuEnabled: Boolean,
        preference: LocalBackendPreference,
        gpuBackendAvailable: Boolean
    ): Boolean = experimentalGpuEnabled &&
        preference != LocalBackendPreference.CPU &&
        preference != LocalBackendPreference.BITNET_LUT &&
        gpuBackendAvailable

    fun retryOnCpu(gpuUsed: Boolean, outputStarted: Boolean, cancelled: Boolean): Boolean =
        gpuUsed && !outputStarted && !cancelled
}

enum class ChipTier { FLAGSHIP, UPPER_MID, MID, ENTRY, UNKNOWN }

data class ChipInfo(val label: String, val tier: ChipTier)

data class LocalDeviceProfile(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val freeStorageBytes: Long,
    val abi: String,
    val cores: Int,
    val lowMemory: Boolean
) {
    val supported64Bit: Boolean get() = abi == "arm64-v8a" || abi == "x86_64"

    val rank: String
        get() = when {
            !supported64Bit -> "Unsupported architecture ($abi)"
            totalRamBytes < 3 * GIB_BYTES -> "Limited memory"
            totalRamBytes < 4 * GIB_BYTES -> "Basic"
            totalRamBytes < 6 * GIB_BYTES -> "Balanced"
            else -> "Higher memory"
        }

    fun fits(estimatedTotalBytes: Long, minimumRamGiB: Int = 2): Boolean =
        supported64Bit &&
            totalRamBytes >= minimumRamGiB * GIB_BYTES * 9 / 10 &&
            estimatedTotalBytes <= totalRamBytes * 60 / 100

    fun canLoad(estimatedTotalBytes: Long, minimumRamGiB: Int = 2): Boolean =
        fits(estimatedTotalBytes, minimumRamGiB) &&
            !lowMemory &&
            availableRamBytes >= estimatedTotalBytes + 256L * 1024 * 1024
}

/**
 * SoC classifier (AndroidHarness pattern) mapping Snapdragon, Dimensity, Exynos,
 * Tensor, and Unisoc chipsets plus clock-frequency fallback.
 */
object ChipClassifier {
    private val codenames = mapOf(
        "kalama" to ChipTier.FLAGSHIP,
        "pineapple" to ChipTier.FLAGSHIP,
        "sun" to ChipTier.FLAGSHIP,
        "taro" to ChipTier.FLAGSHIP,
        "crow" to ChipTier.FLAGSHIP,
        "waipio" to ChipTier.FLAGSHIP,
        "lahaina" to ChipTier.UPPER_MID,
        "kona" to ChipTier.UPPER_MID
    )

    fun classify(
        manufacturer: String,
        soc: String,
        hardware: String,
        board: String,
        maxCoreKhz: Long?,
        cores: Int
    ): ChipInfo {
        val label = listOf(manufacturer, soc)
            .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            .joinToString(" ")
            .ifBlank { hardware.ifBlank { board } }
        val text = "$soc $hardware $board".lowercase(Locale.ROOT)
        return ChipInfo(label, byModel(text) ?: byFrequency(maxCoreKhz, cores))
    }

    private fun byModel(text: String): ChipTier? {
        Regex("sm(\\d{4})").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
            return when {
                n >= 8450 -> ChipTier.FLAGSHIP
                n >= 8000 || n >= 7450 -> ChipTier.UPPER_MID
                n >= 6450 || n in 7000..7449 -> ChipTier.MID
                else -> ChipTier.ENTRY
            }
        }
        Regex("mt(\\d{4})").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
            return when (n) {
                6983, 6985, in 6989..6999 -> ChipTier.FLAGSHIP
                6895, 6896, 6897, 6899 -> ChipTier.UPPER_MID
                6877, 6891, 6893 -> ChipTier.MID
                else -> ChipTier.ENTRY
            }
        }
        Regex("s5e(\\d{4})").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
            return when {
                n >= 9945 -> ChipTier.FLAGSHIP
                n >= 9000 -> ChipTier.UPPER_MID
                n >= 8000 -> ChipTier.MID
                else -> ChipTier.ENTRY
            }
        }
        if (Regex("tensor|gs[1-9]0[1-9]|zuma|laguna").containsMatchIn(text)) return ChipTier.UPPER_MID
        if (Regex("\\bums|\\bsc98|\\bt[67]\\d\\d\\b|spreadtrum|unisoc").containsMatchIn(text)) return ChipTier.ENTRY
        return codenames.entries.firstOrNull { Regex("\\b${it.key}\\b").containsMatchIn(text) }?.value
    }

    private fun byFrequency(maxCoreKhz: Long?, cores: Int): ChipTier = when {
        maxCoreKhz == null -> ChipTier.UNKNOWN
        cores >= 8 && maxCoreKhz >= 3_000_000 -> ChipTier.UPPER_MID
        maxCoreKhz >= 2_400_000 -> ChipTier.MID
        else -> ChipTier.ENTRY
    }
}

/**
 * Atomic-Chat-style `model.yml` manifest capturing verified local artifact integrity,
 * model architecture metadata, MoE active parameters, KV cache quantization, and optional adapters.
 */
@Serializable
data class LocalModelManifest(
    val id: String,
    val name: String,
    val architecture: String = "llama",
    val format: String = "gguf",
    val quantization: String = "",
    val backend: String = LocalBackendPreference.AUTO.name,
    val kvQuant: String = KvCacheQuantMode.Q8_0.name,
    val maxContext: Int = 8192,
    val kvBytesPerTokenF16: Long = 256 * 1024L,
    val bytes: Long = 0L,
    val sha256: String = "",
    val runtimeVersion: String = "llama-cpp",
    val isMoE: Boolean = false,
    val expertCount: Int = 0,
    val activeExpertCount: Int = 0,
    val projectorFile: String? = null,
    val loraAdapters: List<String> = emptyList()
) {
    fun toYaml(): String = buildString {
        appendLine("id: ${id.trim()}")
        appendLine("name: ${name.replace("\n", " ").trim()}")
        appendLine("architecture: $architecture")
        appendLine("format: $format")
        if (quantization.isNotBlank()) appendLine("quantization: $quantization")
        appendLine("backend: $backend")
        appendLine("kv_quant: $kvQuant")
        appendLine("max_context: $maxContext")
        appendLine("kv_bytes_per_token_f16: $kvBytesPerTokenF16")
        appendLine("bytes: $bytes")
        if (sha256.isNotBlank()) appendLine("sha256: $sha256")
        appendLine("runtime_version: $runtimeVersion")
        appendLine("is_moe: $isMoE")
        if (expertCount > 0) appendLine("expert_count: $expertCount")
        if (activeExpertCount > 0) appendLine("active_expert_count: $activeExpertCount")
        if (!projectorFile.isNullOrBlank()) appendLine("projector_file: $projectorFile")
        if (loraAdapters.isNotEmpty()) {
            appendLine("lora_adapters:")
            loraAdapters.forEach { appendLine("  - $it") }
        }
    }

    companion object {
        fun fromYaml(raw: String): LocalModelManifest? {
            val map = linkedMapOf<String, String>()
            val adapters = mutableListOf<String>()
            var readingAdapters = false
            for (rawLine in raw.lines()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                if (readingAdapters && trimmed.startsWith("- ")) {
                    adapters.add(trimmed.removePrefix("- ").trim())
                    continue
                }
                readingAdapters = false
                val colon = trimmed.indexOf(':')
                if (colon <= 0) continue
                val key = trimmed.substring(0, colon).trim()
                val value = trimmed.substring(colon + 1).trim()
                if (key == "lora_adapters" && value.isEmpty()) {
                    readingAdapters = true
                } else {
                    map[key] = value
                }
            }
            val id = map["id"]?.takeIf { it.isNotBlank() } ?: return null
            return LocalModelManifest(
                id = id,
                name = map["name"].orEmpty().ifBlank { id },
                architecture = map["architecture"].orEmpty().ifBlank { "llama" },
                format = map["format"].orEmpty().ifBlank { "gguf" },
                quantization = map["quantization"].orEmpty(),
                backend = map["backend"].orEmpty().ifBlank { LocalBackendPreference.AUTO.name },
                kvQuant = map["kv_quant"].orEmpty().ifBlank { KvCacheQuantMode.Q8_0.name },
                maxContext = map["max_context"]?.toIntOrNull() ?: 8192,
                kvBytesPerTokenF16 = map["kv_bytes_per_token_f16"]?.toLongOrNull() ?: (256 * 1024L),
                bytes = map["bytes"]?.toLongOrNull() ?: 0L,
                sha256 = map["sha256"].orEmpty(),
                runtimeVersion = map["runtime_version"].orEmpty().ifBlank { "llama-cpp" },
                isMoE = map["is_moe"]?.toBooleanStrictOrNull() ?: false,
                expertCount = map["expert_count"]?.toIntOrNull() ?: 0,
                activeExpertCount = map["active_expert_count"]?.toIntOrNull() ?: 0,
                projectorFile = map["projector_file"]?.takeIf { it.isNotBlank() },
                loraAdapters = adapters
            )
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(256 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun verifySha256(file: File, expectedSha256: String): Boolean {
            val cleanExpected = expectedSha256.trim().lowercase(Locale.ROOT)
            if (cleanExpected.isBlank()) return true
            if (!file.isFile || !file.canRead()) return false
            return computeSha256(file) == cleanExpected
        }
    }
}

/** Builds human-readable non-blocking resource & configuration warnings (AndroidHarness pattern). */
fun buildLocalModelWarnings(
    device: LocalDeviceProfile,
    fileBytes: Long,
    estimate: GgufMetadata.Estimate,
    requestedContext: Int,
    requestedThreads: Int,
    kvQuant: KvCacheQuantMode = KvCacheQuantMode.Q8_0,
    useMmap: Boolean = true,
    projectorBytes: Long = 0L
): List<String> = buildList {
    if (!device.supported64Bit) {
        add("Unsupported CPU architecture (${device.abi}). 64-bit ARM or x86_64 is required.")
    }
    val estTotal = estimate.estimatedTotalMemoryBytes(
        totalFileBytes = fileBytes,
        contextTokens = requestedContext,
        projectorBytes = projectorBytes,
        kvQuant = kvQuant,
        useMmap = useMmap
    )
    if (!device.fits(estTotal)) {
        val estGb = String.format(Locale.US, "%.1f", estTotal / 1_073_741_824.0)
        val ramGb = String.format(Locale.US, "%.1f", device.totalRamBytes / 1_073_741_824.0)
        add("Estimated working memory (~$estGb GB) exceeds recommended share of $ramGb GB RAM.")
    }
    if (requestedContext > estimate.maxContext) {
        add("Requested context ($requestedContext) exceeds model training length (${estimate.maxContext}).")
    }
    if (requestedThreads > device.cores) {
        add("Configured $requestedThreads threads exceeds ${device.cores} physical cores and may cause contention.")
    }
    if (estimate.isMoE && useMmap) {
        add("Sparse MoE (${estimate.activeExpertCount}/${estimate.expertCount} active experts) streaming active working set via mmap.")
    }
}
