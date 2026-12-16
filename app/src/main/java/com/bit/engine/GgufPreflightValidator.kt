package com.bit.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.util.Log
import com.bit.local.GgufMetadata
import com.bit.models.enums.PathType
import com.bit.models.table_schema.Model
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale

/**
 * Pre-flight validator for GGUF model files.
 *
 * Uses [GgufMetadata] (bounded 2 MB header probe) and Edge0 sparse-MoE active working-set
 * estimation before allocating native llama.cpp / BitNet memory.
 */
object GgufPreflightValidator {

    private const val TAG = "GgufPreflightValidator"

    sealed class PreflightResult {
        object Valid : PreflightResult()
        data class Incompatible(
            val userMessage: String,
            val technicalDetails: String,
            val requiresDocumentRegrant: Boolean = false
        ) : PreflightResult()
    }

    fun validateModel(context: Context, model: Model): PreflightResult {
        if (model.pathType == PathType.CONTENT_URI || model.modelPath.startsWith("content://")) {
            return validateUri(context, Uri.parse(model.modelPath), model.modelName)
        }
        return validateFile(context, File(model.modelPath))
    }

    fun validateFile(context: Context, file: File): PreflightResult {
        if (!file.exists() || !file.canRead()) {
            return PreflightResult.Incompatible(
                userMessage = "Model file does not exist or cannot be read.",
                technicalDetails = "File unreadable: ${file.absolutePath}"
            )
        }

        val fileSize = file.length()
        val (headerBytes, readCount) = try {
            FileInputStream(file).use { readBoundedPrefix(it) }
        } catch (e: Exception) {
            return PreflightResult.Incompatible(
                userMessage = "Failed to inspect model file header: ${e.message}",
                technicalDetails = "I/O error during header read: ${e.message}"
            )
        }

        return validateHeaderAndRam(context, headerBytes, readCount, fileSize)
    }

    fun validateUri(context: Context, uri: Uri, modelName: String = ""): PreflightResult {
        val cr = context.contentResolver
        var fileSize = 0L

        try {
            cr.openFileDescriptor(uri, "r")?.use { pfd ->
                fileSize = pfd.statSize
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not determine file size for URI $uri ($modelName): ${e.message}")
        }

        val (headerBytes, readCount) = try {
            cr.openInputStream(uri)?.use { readBoundedPrefix(it) } ?: (ByteArray(0) to 0)
        } catch (e: Exception) {
            val isPermDenial = com.bit.util.SafAccess.isPermissionDenialError(e)
            val label = modelName.ifBlank { "this model" }
            val userMessage = if (isPermDenial) {
                "Android denied storage access to '$label' (Downloads provider permission expired). Tap 'Re-select File' to grant permanent access."
            } else {
                "Failed to open model stream: ${e.message}"
            }
            return PreflightResult.Incompatible(
                userMessage = userMessage,
                technicalDetails = "I/O error reading URI $uri: ${e.message}",
                requiresDocumentRegrant = isPermDenial
            )
        }

        return validateHeaderAndRam(context, headerBytes, readCount, fileSize)
    }

    fun inspectFile(file: File): GgufMetadata.Estimate? = runCatching {
        if (!file.isFile || !file.canRead()) return@runCatching null
        val (buf, n) = FileInputStream(file).use { readBoundedPrefix(it) }
        if (n < 24) return@runCatching null
        GgufMetadata.inspect(buf.copyOf(n))
    }.getOrNull()

    internal fun readBoundedPrefix(input: InputStream, maxBytes: Int = GgufMetadata.PROBE_BYTES): Pair<ByteArray, Int> {
        val buf = ByteArray(maxBytes)
        var offset = 0
        while (offset < maxBytes) {
            val read = input.read(buf, offset, maxBytes - offset)
            if (read <= 0) break
            offset += read
        }
        return buf to offset
    }

    internal fun validateHeaderAndRam(
        context: Context,
        buf: ByteArray,
        n: Int,
        totalSize: Long,
        useMmap: Boolean = true
    ): PreflightResult {
        if (n < 24) {
            return PreflightResult.Incompatible(
                userMessage = "Model file is empty, truncated, or corrupted.",
                technicalDetails = "Read only $n bytes from header"
            )
        }

        val slice = if (buf.size == n) buf else buf.copyOf(n)
        val estimate = try {
            GgufMetadata.inspect(slice)
        } catch (e: IllegalArgumentException) {
            return PreflightResult.Incompatible(
                userMessage = e.message ?: "Invalid GGUF model header.",
                technicalDetails = "GGUF metadata check failed: ${e.message}"
            )
        } catch (e: Exception) {
            return PreflightResult.Incompatible(
                userMessage = "Unable to inspect GGUF metadata: ${e.message}",
                technicalDetails = "GGUF metadata inspection exception: ${e.javaClass.simpleName}: ${e.message}"
            )
        }

        if (totalSize > 0L) {
            val activeBytes = estimate.estimatedActiveWeightsBytes(totalSize, useMmap)
            val ramCheck = checkRamHeadroom(context, activeBytes, estimate)
            if (ramCheck != null) return ramCheck
        }

        return PreflightResult.Valid
    }

    private fun checkRamHeadroom(
        context: Context,
        activeWeightsBytes: Long,
        estimate: GgufMetadata.Estimate
    ): PreflightResult.Incompatible? {
        try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager?.getMemoryInfo(memInfo)
            val freeRam = memInfo.availMem

            // Reserve 300 MB for OS/runtime stability alongside active resident weights
            if (activeWeightsBytes > 0 && freeRam > 0 && activeWeightsBytes > (freeRam - 300_000_000L)) {
                val reqGb = String.format(Locale.US, "%.1f", activeWeightsBytes / 1_073_741_824.0)
                val freeGb = String.format(Locale.US, "%.1f", freeRam / 1_073_741_824.0)
                val moeNote = if (estimate.isMoE) {
                    " (active ${estimate.activeExpertCount}/${estimate.expertCount} MoE experts)"
                } else {
                    ""
                }
                return PreflightResult.Incompatible(
                    userMessage = "This model needs ~${reqGb} GB active RAM$moeNote, but only ${freeGb} GB is free on your device.",
                    technicalDetails = "Insufficient RAM headroom: free=${freeRam / (1024 * 1024)}MB, activeRequired=${activeWeightsBytes / (1024 * 1024)}MB"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "RAM headroom check exception: ${e.message}")
        }
        return null
    }
}
