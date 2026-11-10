package com.bit.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.bit.models.table_schema.Model
import com.bit.models.enums.PathType
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pre-flight validator for GGUF model files.
 *
 * Inspects the initial 4KB-8KB GGUF metadata header and host device RAM
 * prior to allocating memory or invoking native llama.cpp runtimes.
 */
object GgufPreflightValidator {

    private const val TAG = "GgufPreflightValidator"
    private val GGUF_MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

    sealed class PreflightResult {
        object Valid : PreflightResult()
        data class Incompatible(val userMessage: String, val technicalDetails: String) : PreflightResult()
    }

    /**
     * Inspect a [Model] record prior to passing to the inference service.
     */
    fun validateModel(context: Context, model: Model): PreflightResult {
        if (model.pathType == PathType.CONTENT_URI || model.modelPath.startsWith("content://")) {
            return validateUri(context, Uri.parse(model.modelPath), model.modelName)
        }
        return validateFile(context, File(model.modelPath))
    }

    /**
     * Inspect a local [File] prior to loading.
     */
    fun validateFile(context: Context, file: File): PreflightResult {
        if (!file.exists() || !file.canRead()) {
            return PreflightResult.Incompatible(
                userMessage = "Model file does not exist or cannot be read.",
                technicalDetails = "File unreadable: ${file.absolutePath}"
            )
        }

        // 1. RAM Headroom Check
        val fileSize = file.length()
        val ramCheck = checkRamHeadroom(context, fileSize)
        if (ramCheck != null) return ramCheck

        // 2. Read first 8KB of the GGUF header
        val headerBytes = ByteArray(8192)
        val readCount = try {
            FileInputStream(file).use { it.read(headerBytes) }
        } catch (e: Exception) {
            return PreflightResult.Incompatible(
                userMessage = "Failed to inspect model file header: ${e.message}",
                technicalDetails = "I/O error during header read: ${e.message}"
            )
        }

        return validateHeaderBytes(headerBytes, readCount, fileSize)
    }

    /**
     * Inspect an Android SAF [Uri] prior to loading.
     */
    fun validateUri(context: Context, uri: Uri, modelName: String = ""): PreflightResult {
        val cr = context.contentResolver
        var fileSize = 0L

        try {
            cr.openFileDescriptor(uri, "r")?.use { pfd ->
                fileSize = pfd.statSize
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not determine file size for URI $uri: ${e.message}")
        }

        // 1. RAM Headroom Check
        if (fileSize > 0) {
            val ramCheck = checkRamHeadroom(context, fileSize)
            if (ramCheck != null) return ramCheck
        }

        // 2. Read first 8KB
        val headerBytes = ByteArray(8192)
        var readCount = 0
        try {
            cr.openInputStream(uri)?.use { stream ->
                readCount = stream.read(headerBytes)
            }
        } catch (e: Exception) {
            return PreflightResult.Incompatible(
                userMessage = "Failed to open model stream: ${e.message}",
                technicalDetails = "I/O error reading URI $uri: ${e.message}"
            )
        }

        return validateHeaderBytes(headerBytes, readCount, fileSize)
    }

    private fun checkRamHeadroom(context: Context, fileSize: Long): PreflightResult.Incompatible? {
        try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager?.getMemoryInfo(memInfo)
            val freeRam = memInfo.availMem

            // Models need roughly file size + 300MB buffer for context and system stability
            if (fileSize > 0 && fileSize > (freeRam - 300_000_000L)) {
                val reqGb = String.format(Locale.US, "%.1f", fileSize / (1024.0 * 1024.0 * 1024.0))
                val freeGb = String.format(Locale.US, "%.1f", freeRam / (1024.0 * 1024.0 * 1024.0))
                return PreflightResult.Incompatible(
                    userMessage = "This model requires ${reqGb} GB RAM, but only ${freeGb} GB is free on your device.",
                    technicalDetails = "Insufficient RAM headroom: free=${freeRam / (1024 * 1024)}MB, required=${fileSize / (1024 * 1024)}MB"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "RAM headroom check exception: ${e.message}")
        }
        return null
    }

    private fun validateHeaderBytes(buf: ByteArray, n: Int, totalSize: Long): PreflightResult {
        if (n < 4) {
            return PreflightResult.Incompatible(
                userMessage = "Model file is empty or corrupted.",
                technicalDetails = "Read only $n bytes from header"
            )
        }

        // Check GGUF Magic "GGUF"
        val isGguf = buf[0] == GGUF_MAGIC[0] &&
                     buf[1] == GGUF_MAGIC[1] &&
                     buf[2] == GGUF_MAGIC[2] &&
                     buf[3] == GGUF_MAGIC[3]

        if (!isGguf) {
            return PreflightResult.Incompatible(
                userMessage = "This file is not a valid GGUF model (missing GGUF header). It may be corrupted or still downloading.",
                technicalDetails = "GGUF magic bytes mismatch at offset 0"
            )
        }

        // Convert the 8KB header to ASCII/ISO-8859-1 to parse metadata keys
        val headerStr = String(buf, 0, n, StandardCharsets.ISO_8859_1)

        // Check for known incompatible architectures in current engine snapshot
        if (headerStr.contains("bonsai2", ignoreCase = true) || headerStr.contains("bonsai", ignoreCase = true)) {
            return PreflightResult.Incompatible(
                userMessage = "This model uses Bonsai hybrid attention which requires engine update v1.3.",
                technicalDetails = "Architecture 'bonsai' detected in GGUF metadata"
            )
        }

        if (headerStr.contains("qwen3.5", ignoreCase = true) || headerStr.contains("qwen35", ignoreCase = true)) {
            // Check if it uses unsupported hybrid attention tensors or PTQ1_0
            if (headerStr.contains("ptq1_0", ignoreCase = true) || headerStr.contains("ptq1", ignoreCase = true)) {
                return PreflightResult.Incompatible(
                    userMessage = "This model uses PTQ1_0 quantization which requires engine update v1.3.",
                    technicalDetails = "Architecture 'qwen35' with PTQ1_0 detected in GGUF metadata"
                )
            }
        }

        if (headerStr.contains("ptq1_0", ignoreCase = true) || headerStr.contains("ptq2_0", ignoreCase = true)) {
            return PreflightResult.Incompatible(
                userMessage = "This model uses PTQ1_0 quantization which requires engine update v1.3.",
                technicalDetails = "Unsupported PTQ quantization type detected in GGUF metadata"
            )
        }

        if (headerStr.contains("mxfp4", ignoreCase = true) || headerStr.contains("mxfp8", ignoreCase = true)) {
            return PreflightResult.Incompatible(
                userMessage = "This model uses MXFP quantization which requires engine update v1.3.",
                technicalDetails = "Unsupported MXFP quantization detected in GGUF metadata"
            )
        }

        return PreflightResult.Valid
    }
}
