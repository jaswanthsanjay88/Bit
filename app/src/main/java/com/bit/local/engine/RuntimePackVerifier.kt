package com.bit.local.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

enum class RuntimeDistributionChannel {
    /** Google Play builds: native engines ship via Play Feature Delivery Dynamic Feature Modules. */
    PLAY_FEATURE_DELIVERY,
    /** Side-loaded / GitHub APK builds: direct OTA .so fetching via ModelDownloadService is allowed. */
    GITHUB_DIRECT_OTA
}

@Serializable
data class RuntimeArtifactEntry(
    val name: String,
    val abi: String,
    val relativePath: String,
    val sha256: String,
    val sizeBytes: Long,
    val engineKind: EngineKind = EngineKind.LLAMA_CPP,
    val version: String = "1.0.0"
)

@Serializable
data class RuntimeDescriptor(
    val schemaVersion: Int = 1,
    val engineVersion: String,
    val publishedAtUtc: String,
    val signatureAlgorithm: String = "ML-DSA-87",
    val signatureBase64: String,
    val publicKeyFingerprint: String,
    val artifacts: List<RuntimeArtifactEntry> = emptyList()
)

fun interface PqcSignatureVerifier {
    fun verifyMlDsa87(payloadBytes: ByteArray, signatureBase64: String, publicKeyFingerprint: String): Boolean
}

data class RuntimeVerificationReport(
    val verified: Boolean,
    val sha256Matched: Int,
    val pqcSignatureVerified: Boolean,
    val rejectedReason: String? = null
)

/**
 * Cryptographic verifier for decoupled native engine packs (`runtime-descriptor.json`)
 * enforcing both SHA-256 checksums and PQC ML-DSA-87 signature verification, as well
 * as Play Store vs. GitHub APK dynamic-loading policy.
 */
object RuntimePackVerifier {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun isDynamicOtaAllowed(channel: RuntimeDistributionChannel): Boolean =
        channel == RuntimeDistributionChannel.GITHUB_DIRECT_OTA

    fun parseDescriptor(rawJson: String): RuntimeDescriptor =
        json.decodeFromString(RuntimeDescriptor.serializer(), rawJson)

    fun canonicalPayloadForSigning(descriptor: RuntimeDescriptor): ByteArray {
        val canonical = buildString {
            append(descriptor.schemaVersion).append('|')
            append(descriptor.engineVersion).append('|')
            append(descriptor.publishedAtUtc).append('|')
            append(descriptor.signatureAlgorithm).append('|')
            append(descriptor.publicKeyFingerprint)
            descriptor.artifacts.sortedBy { "${it.abi}:${it.name}" }.forEach { art ->
                append('|').append(art.abi)
                append(':').append(art.name)
                append(':').append(art.sha256.lowercase(Locale.ROOT))
                append(':').append(art.sizeBytes)
            }
        }
        return canonical.toByteArray(Charsets.UTF_8)
    }

    fun parseSha256Sums(sha256SumsText: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        sha256SumsText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val parts = line.split(Regex("\\s+"), limit = 2)
                if (parts.size == 2) {
                    val hash = parts[0].lowercase(Locale.ROOT)
                    val filename = parts[1].trim().removePrefix("*").substringAfterLast('/')
                    if (hash.length == 64) {
                        map[filename] = hash
                    }
                }
            }
        return map
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyPack(
        descriptor: RuntimeDescriptor,
        artifactRootDir: File,
        channel: RuntimeDistributionChannel,
        sha256SumsFile: File? = null,
        pqcVerifier: PqcSignatureVerifier? = null
    ): RuntimeVerificationReport {
        if (!isDynamicOtaAllowed(channel) && descriptor.artifacts.isNotEmpty()) {
            return RuntimeVerificationReport(
                verified = false,
                sha256Matched = 0,
                pqcSignatureVerified = false,
                rejectedReason = "Dynamic .so OTA loading is disabled under Google Play Feature Delivery policy."
            )
        }
        if (!descriptor.signatureAlgorithm.equals("ML-DSA-87", ignoreCase = true)) {
            return RuntimeVerificationReport(
                verified = false,
                sha256Matched = 0,
                pqcSignatureVerified = false,
                rejectedReason = "Unsupported runtime signature algorithm: ${descriptor.signatureAlgorithm}"
            )
        }
        if (descriptor.signatureBase64.isBlank() || descriptor.publicKeyFingerprint.isBlank()) {
            return RuntimeVerificationReport(
                verified = false,
                sha256Matched = 0,
                pqcSignatureVerified = false,
                rejectedReason = "Missing ML-DSA-87 signature or public key fingerprint"
            )
        }
        if (pqcVerifier == null) {
            return RuntimeVerificationReport(
                verified = false,
                sha256Matched = 0,
                pqcSignatureVerified = false,
                rejectedReason = "ML-DSA-87 signature verifier is unavailable"
            )
        }

        val sigOk = pqcVerifier.verifyMlDsa87(
            payloadBytes = canonicalPayloadForSigning(descriptor),
            signatureBase64 = descriptor.signatureBase64,
            publicKeyFingerprint = descriptor.publicKeyFingerprint
        )
        if (!sigOk) {
            return RuntimeVerificationReport(
                verified = false,
                sha256Matched = 0,
                pqcSignatureVerified = false,
                rejectedReason = "ML-DSA-87 signature verification failed"
            )
        }

        val sumsMap = sha256SumsFile?.takeIf { it.isFile }?.let {
            parseSha256Sums(it.readText())
        }.orEmpty()

        var verifiedCount = 0
        for (artifact in descriptor.artifacts) {
            val file = File(artifactRootDir, artifact.relativePath)
            if (!file.isFile) {
                return RuntimeVerificationReport(
                    verified = false,
                    sha256Matched = verifiedCount,
                    pqcSignatureVerified = true,
                    rejectedReason = "Missing runtime artifact: ${artifact.relativePath}"
                )
            }
            if (artifact.sizeBytes > 0 && file.length() != artifact.sizeBytes) {
                return RuntimeVerificationReport(
                    verified = false,
                    sha256Matched = verifiedCount,
                    pqcSignatureVerified = true,
                    rejectedReason = "Size mismatch for ${artifact.name}"
                )
            }
            val actualHash = sha256Hex(file)
            val expectedHash = artifact.sha256.lowercase(Locale.ROOT)
            if (actualHash != expectedHash) {
                return RuntimeVerificationReport(
                    verified = false,
                    sha256Matched = verifiedCount,
                    pqcSignatureVerified = true,
                    rejectedReason = "SHA-256 mismatch for ${artifact.name}"
                )
            }
            val sumFileHash = sumsMap[artifact.name] ?: sumsMap[artifact.relativePath.substringAfterLast('/')]
            if (sumsMap.isNotEmpty() && sumFileHash != actualHash) {
                return RuntimeVerificationReport(
                    verified = false,
                    sha256Matched = verifiedCount,
                    pqcSignatureVerified = true,
                    rejectedReason = "SHA256SUMS mismatch for ${artifact.name}"
                )
            }
            verifiedCount++
        }

        return RuntimeVerificationReport(
            verified = true,
            sha256Matched = verifiedCount,
            pqcSignatureVerified = true,
            rejectedReason = null
        )
    }
}
