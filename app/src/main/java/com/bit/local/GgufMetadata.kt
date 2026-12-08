package com.bit.local

import java.io.File
import java.io.FileInputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bounded GGUF v2/v3 header parser combining AndroidHarness KV/context estimation
 * with Edge0 sparse MoE active-expert working-set estimation.
 *
 * Reads at most [PROBE_BYTES] (2 MB) from the header—never loads tensor payloads.
 */
object GgufMetadata {
    const val PROBE_BYTES = 2 * 1024 * 1024

    private const val GGUF_MAGIC_G: Byte = 'G'.code.toByte()
    private const val GGUF_MAGIC_U: Byte = 'U'.code.toByte()
    private const val GGUF_MAGIC_F: Byte = 'F'.code.toByte()

    data class Estimate(
        val architecture: String = "unknown",
        val kvBytesPerTokenF16: Long = 256 * 1024L,
        val maxContext: Int = 8192,
        val tensorCount: Long = 0L,
        val version: Int = 3,
        val expertCount: Int = 0,
        val activeExpertCount: Int = 0,
        val fileType: Int? = null,
        val chatTemplate: String? = null
    ) {
        val isMoE: Boolean get() = expertCount > 1 && activeExpertCount in 1 until expertCount

        fun kvBytesPerToken(kvQuant: KvCacheQuantMode = KvCacheQuantMode.Q8_0): Long =
            (kvBytesPerTokenF16 * kvQuant.kvMemoryRatio).toLong().coerceAtLeast(8 * 1024L)

        /**
         * Edge0 active working-set estimation:
         * When memory-mapped (`useMmap = true`) and sparse MoE metadata is present,
         * active resident weights approximate shared weights (~25%) + active expert share
         * rather than locking up if the full disk checkpoint exceeds free RAM.
         */
        fun estimatedActiveWeightsBytes(totalFileBytes: Long, useMmap: Boolean = true): Long {
            if (totalFileBytes <= 0L) return 0L
            if (!useMmap || !isMoE) return totalFileBytes
            val activeExpertShare = activeExpertCount.toDouble() / expertCount.toDouble()
            val residentRatio = (0.25 + 0.75 * activeExpertShare).coerceIn(0.30, 1.0)
            return (totalFileBytes * residentRatio).toLong()
        }

        fun estimatedTotalMemoryBytes(
            totalFileBytes: Long,
            contextTokens: Int,
            projectorBytes: Long = 0L,
            kvQuant: KvCacheQuantMode = KvCacheQuantMode.Q8_0,
            useMmap: Boolean = true
        ): Long {
            val activeWeights = estimatedActiveWeightsBytes(totalFileBytes, useMmap)
            val kvCacheBytes = contextTokens.coerceAtLeast(1).toLong() * kvBytesPerToken(kvQuant)
            val runtimeOverhead = 384L * 1024 * 1024
            return activeWeights + projectorBytes + kvCacheBytes + runtimeOverhead
        }
    }

    fun inspectFile(file: File): Estimate {
        require(file.isFile) { "GGUF file does not exist: ${file.absolutePath}" }
        val toRead = file.length().coerceAtMost(PROBE_BYTES.toLong()).toInt()
        val buf = ByteArray(toRead)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < toRead) {
                val n = input.read(buf, offset, toRead - offset)
                if (n <= 0) break
                offset += n
            }
            return inspect(if (offset == toRead) buf else buf.copyOf(offset))
        }
    }

    fun inspect(bytes: ByteArray): Estimate {
        require(
            bytes.size >= 24 &&
                bytes[0] == GGUF_MAGIC_G &&
                bytes[1] == GGUF_MAGIC_G &&
                bytes[2] == GGUF_MAGIC_U &&
                bytes[3] == GGUF_MAGIC_F
        ) { "This file is not a valid GGUF model (missing GGUF header)." }

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4)
        val version = buffer.int
        require(version in 2..3) { "Unsupported GGUF version $version. Use GGUF v2 or v3." }

        val tensorCount = buffer.long
        require(tensorCount > 0L) { "This GGUF file contains no model tensors." }

        val kvCount = buffer.long
        require(kvCount in 1..200_000L) { "Invalid GGUF metadata count ($kvCount)." }

        val numbers = mutableMapOf<String, Long>()
        var architecture: String? = null
        var chatTemplate: String? = null
        var splitCount = 0L

        fun readString(): String {
            val length = buffer.long
            require(length in 0..PROBE_BYTES.toLong()) { "Invalid GGUF string length." }
            if (length > buffer.remaining()) throw BufferUnderflowException()
            val data = ByteArray(length.toInt())
            buffer.get(data)
            return data.toString(Charsets.UTF_8)
        }

        fun readScalar(type: Int): Long? {
            return when (type) {
                0 -> {
                    if (buffer.remaining() < 1) throw BufferUnderflowException()
                    buffer.get().toLong() and 0xFFL
                }
                1 -> {
                    if (buffer.remaining() < 1) throw BufferUnderflowException()
                    buffer.get().toLong()
                }
                2 -> {
                    if (buffer.remaining() < 2) throw BufferUnderflowException()
                    buffer.short.toLong() and 0xFFFFL
                }
                3 -> {
                    if (buffer.remaining() < 2) throw BufferUnderflowException()
                    buffer.short.toLong()
                }
                4 -> {
                    if (buffer.remaining() < 4) throw BufferUnderflowException()
                    buffer.int.toLong() and 0xFFFFFFFFL
                }
                5 -> {
                    if (buffer.remaining() < 4) throw BufferUnderflowException()
                    buffer.int.toLong()
                }
                6 -> {
                    if (buffer.remaining() < 4) throw BufferUnderflowException()
                    buffer.float
                    null
                }
                7 -> {
                    if (buffer.remaining() < 1) throw BufferUnderflowException()
                    buffer.get().toLong()
                }
                8 -> {
                    readString()
                    null
                }
                10, 11 -> {
                    if (buffer.remaining() < 8) throw BufferUnderflowException()
                    buffer.long
                }
                12 -> {
                    if (buffer.remaining() < 8) throw BufferUnderflowException()
                    buffer.double
                    null
                }
                else -> throw IllegalArgumentException("Invalid GGUF metadata value type ($type).")
            }
        }

        try {
            val entriesToRead = kvCount.toInt()
            for (i in 0 until entriesToRead) {
                val key = readString()
                if (buffer.remaining() < 4) throw BufferUnderflowException()
                val type = buffer.int
                if (type == 9) {
                    if (buffer.remaining() < 12) throw BufferUnderflowException()
                    val elemType = buffer.int
                    val arrLen = buffer.long
                    require(arrLen in 0..1_000_000L && elemType != 9) { "Invalid GGUF array metadata." }
                    for (j in 0 until arrLen.toInt()) {
                        readScalar(elemType)
                    }
                } else if (key == "general.architecture" && type == 8) {
                    architecture = readString()
                } else if (key == "tokenizer.chat_template" && type == 8) {
                    chatTemplate = readString()
                } else {
                    val number = readScalar(type)
                    if (number != null) {
                        numbers[key] = number
                        if (key == "split.count") splitCount = number
                    }
                }
            }
        } catch (_: BufferUnderflowException) {
            // Large tokenizer vocabularies can exceed the 2 MB header probe; keep parsed architecture values.
        }

        require(splitCount <= 1L) {
            "Split GGUF models ($splitCount shards) are not supported. Use a single-file GGUF."
        }

        val arch = architecture?.takeIf { it.isNotBlank() }
            ?: return Estimate(tensorCount = tensorCount, version = version)

        val rawCtx = numbers["$arch.context_length"] ?: 8192L
        require(rawCtx > 0L) { "Invalid model context length ($rawCtx)." }
        val maxContext = rawCtx.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val fileType = numbers["general.file_type"]?.toInt()
        val expertCount = (numbers["$arch.expert_count"] ?: 0L).toInt().coerceAtLeast(0)
        val activeExpertCount = (numbers["$arch.expert_used_count"] ?: 0L).toInt().coerceAtLeast(0)

        val fallback = Estimate(
            architecture = arch,
            maxContext = maxContext,
            tensorCount = tensorCount,
            version = version,
            expertCount = expertCount,
            activeExpertCount = activeExpertCount,
            fileType = fileType,
            chatTemplate = chatTemplate
        )

        val layers = numbers["$arch.block_count"] ?: return fallback
        val heads = numbers["$arch.attention.head_count"] ?: return fallback
        val kvHeads = numbers["$arch.attention.head_count_kv"] ?: heads
        val embedding = numbers["$arch.embedding_length"] ?: return fallback

        if (layers !in 1..1024 || heads !in 1..1024 || kvHeads !in 1..1024 || embedding !in 1..65536) {
            return fallback
        }
        val keySize = numbers["$arch.attention.key_length"] ?: (embedding / heads)
        val valueSize = numbers["$arch.attention.value_length"] ?: (embedding / heads)
        if (keySize !in 1..65536 || valueSize !in 1..65536) return fallback

        val kvF16 = (2L * layers * kvHeads * (keySize + valueSize)).coerceAtLeast(24 * 1024L)
        if (kvF16 > 64 * 1024 * 1024L) return fallback

        return Estimate(
            architecture = arch,
            kvBytesPerTokenF16 = kvF16,
            maxContext = maxContext,
            tensorCount = tensorCount,
            version = version,
            expertCount = expertCount,
            activeExpertCount = activeExpertCount,
            fileType = fileType,
            chatTemplate = chatTemplate
        )
    }
}
