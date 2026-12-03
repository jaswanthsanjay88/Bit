package com.bit.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class StoredImage(
    val file: File,
    val mime: String,
    val width: Int? = null,
    val height: Int? = null,
    val originalBytes: Long? = null
)

data class StoredImageMeta(
    val name: String,
    val mime: String,
    val width: Int? = null,
    val height: Int? = null,
    val bytes: Long? = null,
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
    val originalMime: String? = null,
    val originalBytes: Long? = null,
    val origin: String? = null,
    val caption: String? = null,
    val workspacePath: String? = null,
    val imageId: String? = null
)

/**
 * Persists user-attached and tool-captured images on disk (downscaled preview + optional full-res original)
 * and resolves them to base64 or raw bytes on demand without bloating database records.
 * Ported from AndroidHarness ImageStore.
 */
class ImageStore(private val context: Context) {

    val imagesDir: File = File(context.applicationContext.filesDir, "images").apply { mkdirs() }

    fun import(uri: Uri, keepOriginal: Boolean = true): StoredImage? {
        val resolver = context.contentResolver
        val sourceMime = resolver.getType(uri) ?: "image/png"
        val mime = if (sourceMime.equals("image/jpeg", ignoreCase = true) || sourceMime.equals("image/jpg", ignoreCase = true)) {
            "image/jpeg"
        } else {
            "image/png"
        }
        val ext = if (mime == "image/jpeg") "jpg" else "png"
        val file = File(imagesDir, "${UUID.randomUUID()}.$ext")
        val original = originalFile(file.name)
        var origCount: Long? = null
        return try {
            if (keepOriginal) {
                original.parentFile?.mkdirs()
                val input = resolver.openInputStream(uri) ?: error("Image cannot be read")
                input.use { source ->
                    original.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= ORIGINAL_BYTE_LIMIT) { "Image exceeds the 64 MB attachment limit" }
                            output.write(buffer, 0, count)
                        }
                        origCount = total
                    }
                }
            }
            fun openStream() = if (keepOriginal) {
                original.inputStream()
            } else {
                resolver.openInputStream(uri) ?: error("Image cannot be read")
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image dimensions" }

            val bitmap = openStream().use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
                    }
                )
            } ?: error("Image cannot be decoded")

            val outW: Int
            val outH: Int
            try {
                val scaled = maybeDownscaleExact(bitmap, MAX_EDGE)
                outW = scaled.width
                outH = scaled.height
                try {
                    file.outputStream().use { out ->
                        val ok = if (ext == "jpg") {
                            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                        } else {
                            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                        }
                        check(ok) { "Failed to write preview image" }
                    }
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
            } finally {
                bitmap.recycle()
            }
            StoredImage(file, mime, width = outW, height = outH, originalBytes = origCount ?: file.length())
        } catch (_: Exception) {
            runCatching { file.delete() }
            if (keepOriginal) runCatching { original.delete() }
            null
        }
    }

    fun importBytes(bytes: ByteArray, mimeHint: String = "image/jpeg", keepOriginal: Boolean = true): StoredImage? {
        if (bytes.isEmpty() || bytes.size.toLong() > ORIGINAL_BYTE_LIMIT) return null
        val mime = if (mimeHint.contains("png", ignoreCase = true)) "image/png" else "image/jpeg"
        val ext = if (mime == "image/jpeg") "jpg" else "png"
        val file = File(imagesDir, "${UUID.randomUUID()}.$ext")
        val original = originalFile(file.name)
        return try {
            if (keepOriginal) {
                original.parentFile?.mkdirs()
                original.writeBytes(bytes)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0)
            val decoded = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
                }
            ) ?: error("Cannot decode bytes")
            val outW: Int
            val outH: Int
            try {
                val scaled = maybeDownscaleExact(decoded, MAX_EDGE)
                outW = scaled.width
                outH = scaled.height
                try {
                    file.outputStream().use { out ->
                        val ok = if (ext == "jpg") scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                        else scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                        check(ok)
                    }
                } finally {
                    if (scaled !== decoded) scaled.recycle()
                }
            } finally {
                decoded.recycle()
            }
            StoredImage(file, mime, width = outW, height = outH, originalBytes = bytes.size.toLong())
        } catch (_: Exception) {
            runCatching { file.delete() }
            if (keepOriginal) runCatching { original.delete() }
            null
        }
    }

    fun saveCloseUp(bitmap: Bitmap, prefix: String = "chat-zoom"): StoredImageMeta {
        val file = File(imagesDir, "$prefix-${UUID.randomUUID()}.png")
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return StoredImageMeta(
                name = file.name,
                mime = "image/png",
                width = bitmap.width,
                height = bitmap.height,
                bytes = file.length(),
                origin = "image_crop",
                imageId = stableId("stored:${file.name}")
            )
        } catch (e: Exception) {
            runCatching { file.delete() }
            throw e
        }
    }

    fun originalFile(name: String): File {
        val safeName = File(name).name
        return File(File(imagesDir, "originals"), safeName)
    }

    fun savedImageFile(nameOrPath: String): File? {
        val direct = File(nameOrPath)
        if (direct.isAbsolute && direct.isFile) {
            val canonicalImages = runCatching { imagesDir.canonicalPath }.getOrNull()
            val canonicalFile = runCatching { direct.canonicalPath }.getOrNull()
            if (canonicalImages != null && canonicalFile != null && canonicalFile.startsWith(canonicalImages)) {
                return direct
            }
        }
        val leaf = File(nameOrPath.removePrefix(IMAGE_STORE_PREFIX)).name
        if (leaf.isBlank()) return null
        return File(imagesDir, leaf).takeIf { it.isFile }
    }

    fun metadata(nameOrPath: String): StoredImageMeta? {
        val file = savedImageFile(nameOrPath) ?: return null
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        val origFile = originalFile(file.name).takeIf { it.isFile }
        val origInfo = origFile?.let { f ->
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.path, this)
            }
        }
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        return StoredImageMeta(
            name = file.name,
            mime = mime,
            width = info.outWidth.takeIf { it > 0 },
            height = info.outHeight.takeIf { it > 0 },
            bytes = file.length(),
            originalWidth = origInfo?.outWidth?.takeIf { it > 0 },
            originalHeight = origInfo?.outHeight?.takeIf { it > 0 },
            originalMime = origInfo?.outMimeType,
            originalBytes = origFile?.length(),
            imageId = stableId("stored:${file.name}")
        )
    }

    fun resolveBytes(nameOrPath: String): ByteArray? {
        val file = savedImageFile(nameOrPath) ?: return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun resolveBase64(nameOrPath: String): Pair<String, String>? {
        val file = savedImageFile(nameOrPath) ?: return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        return mime to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun delete(nameOrPath: String) {
        val leaf = File(nameOrPath.removePrefix(IMAGE_STORE_PREFIX)).name
        if (leaf.isBlank()) return
        runCatching {
            File(imagesDir, leaf).delete()
            originalFile(leaf).delete()
            File(File(imagesDir, "text"), "$leaf.txt").delete()
        }
    }

    fun remoteToPreviewBytes(bytes: ByteArray): Pair<String, String>? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            val scaled = maybeDownscaleExact(bmp, MAX_EDGE)
            val out = ByteArrayOutputStream()
            try {
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)) return null
                "image/jpeg" to Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (scaled !== bmp) scaled.recycle()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun maybeDownscaleExact(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest.toFloat()
        val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / sample > maxEdge) sample *= 2
        return sample
    }

    companion object {
        const val MAX_EDGE = 1568
        const val ORIGINAL_BYTE_LIMIT = 64L * 1024 * 1024
        const val IMAGE_STORE_PREFIX = "image-store:"

        @Volatile
        private var instance: ImageStore? = null

        fun getInstance(context: Context): ImageStore {
            return instance ?: synchronized(this) {
                instance ?: ImageStore(context.applicationContext).also { instance = it }
            }
        }

        fun stableId(seed: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
            return "img_" + digest.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
