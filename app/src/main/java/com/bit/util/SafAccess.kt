package com.bit.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.bit.global.AppPaths
import java.io.File
import java.io.IOException

/**
 * Reliable Storage Access Framework helpers for local GGUF / VLM model and projector imports.
 *
 * Android's Downloads document provider (`com.android.providers.downloads.documents`, including
 * `msf:` URIs) frequently denies `takePersistableUriPermission` or revokes transient URI grants
 * after the picking Activity finishes or across process restarts.
 */
object SafAccess {

    private const val DOWNLOADS_DOCUMENTS_AUTHORITY = "com.android.providers.downloads.documents"
    private const val MIN_FREE_HEADROOM_BYTES = 128L * 1024L * 1024L

    /**
     * Requests a persistable read grant and verifies via `persistedUriPermissions` whether the
     * system actually recorded it. Never throws.
     */
    fun tryTakePersistableReadPermission(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return hasPersistedReadPermission(context, uri)
    }

    fun hasPersistedReadPermission(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == uri && perm.isReadPermission
            }
        }.getOrDefault(false)
    }

    /**
     * Forwards transient SAF read grants to another internal Activity via `ClipData` + Intent flags
     * so closing the picker Activity does not revoke access while importing.
     */
    fun grantUriClipData(intent: Intent, vararg uris: Uri?) {
        val contentUris = uris.filterNotNull().filter { it.scheme == "content" }
        if (contentUris.isEmpty()) return

        val clip = ClipData.newRawUri("saf_import", contentUris.first())
        for (i in 1 until contentUris.size) {
            clip.addItem(ClipData.Item(contentUris[i]))
        }
        intent.clipData = clip
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
    }

    fun isDownloadsDocumentProvider(uri: Uri): Boolean {
        return uri.authority.equals(DOWNLOADS_DOCUMENTS_AUTHORITY, ignoreCase = true)
    }

    fun shouldCopyToPrivateStorage(
        context: Context,
        uri: Uri,
        hasPersistableGrant: Boolean,
        sizeBytes: Long
    ): Boolean {
        if (!hasPersistableGrant) return true
        if (!isDownloadsDocumentProvider(uri)) return false
        val modelsDir = AppPaths.models(context)
        val usable = modelsDir.usableSpace
        return sizeBytes > 0L && usable >= sizeBytes + MIN_FREE_HEADROOM_BYTES
    }

    fun canSafelyCopyBytes(context: Context, sizeBytes: Long): Boolean {
        if (sizeBytes <= 0L) return true
        val modelsDir = AppPaths.models(context)
        return modelsDir.usableSpace >= sizeBytes + (32L * 1024L * 1024L)
    }

    /**
     * Copies a readable `content://` stream into `<filesDir>/models/<subDir>/` using an atomic
     * temporary file + rename so future app restarts do not depend on external SAF providers.
     */
    @Throws(IOException::class, SecurityException::class)
    fun copyUriToPrivateFile(
        context: Context,
        uri: Uri,
        displayName: String,
        subDir: String = "imported"
    ): File {
        val targetDir = File(AppPaths.models(context), subDir).apply { mkdirs() }
        val resolvedName = displayName.ifBlank { queryDisplayName(context, uri) }
        val cleanName = sanitizeFileName(resolvedName)
        val targetFile = File(targetDir, cleanName)
        if (targetFile.exists() && targetFile.length() > 0L) {
            // Avoid overwriting distinct identically named files unless exact size matches already
            val sourceSize = queryFileSize(context, uri)
            if (sourceSize > 0L && targetFile.length() == sourceSize) {
                return targetFile
            }
        }

        val finalTarget = if (targetFile.exists()) {
            val base = cleanName.substringBeforeLast('.', cleanName)
            val ext = cleanName.substringAfterLast('.', "")
            val suffix = System.currentTimeMillis().toString().takeLast(6)
            val stamped = if (ext.isNotEmpty()) "${base}_$suffix.$ext" else "${base}_$suffix"
            File(targetDir, stamped)
        } else {
            targetFile
        }

        val tmpFile = File(targetDir, ".${finalTarget.name}.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open document stream for $uri")
            input.use { src ->
                tmpFile.outputStream().use { dst ->
                    val buffer = ByteArray(DEFAULT_COPY_BUFFER_BYTES)
                    while (true) {
                        val read = src.read(buffer)
                        if (read <= 0) break
                        dst.write(buffer, 0, read)
                    }
                    dst.flush()
                }
            }
            if (tmpFile.length() <= 0L) {
                throw IOException("Imported file is empty: ${finalTarget.name}")
            }
            if (!tmpFile.renameTo(finalTarget)) {
                tmpFile.copyTo(finalTarget, overwrite = true)
                tmpFile.delete()
            }
            return finalTarget
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            if (e is IOException || e is SecurityException) throw e
            throw IOException("Failed to import model file: ${e.message}", e)
        }
    }

    fun isPermissionDenialError(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is SecurityException) return true
        return isPermissionDenialMessage(error.message)
    }

    fun isPermissionDenialMessage(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        return message.contains("Permission Denial", ignoreCase = true) ||
            message.contains("ACTION_OPEN_DOCUMENT", ignoreCase = true) ||
            message.contains("requires that you obtain access", ignoreCase = true) ||
            message.contains("DownloadStorageProvider", ignoreCase = true)
    }

    internal fun sanitizeFileName(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val safe = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.')
        return safe.ifBlank { "imported_model.gguf" }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        c.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "imported_model.gguf"
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                }
            }
        }
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        }.getOrDefault(-1L)
    }

    private const val DEFAULT_COPY_BUFFER_BYTES = 256 * 1024
}
