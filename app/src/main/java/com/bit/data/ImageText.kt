package com.bit.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Reads text inside images on-device via ML Kit Latin Text Recognizer (offline) so text-only
 * models or context-evicted older images can still understand visual text content.
 * Cached next to the image under filesDir/images/text/<name>.txt.
 * Ported from AndroidHarness ImageText.
 */
class ImageText(private val store: ImageStore) {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val lock = Mutex()

    suspend fun read(bitmap: Bitmap): String? {
        val usable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            withContext(Dispatchers.Default) { bitmap.copy(Bitmap.Config.ARGB_8888, false) } ?: return null
        } else {
            bitmap
        }
        return try {
            suspendCancellableCoroutine { done ->
                recognizer.process(InputImage.fromBitmap(usable, 0))
                    .addOnSuccessListener { result ->
                        if (done.isActive) done.resume(result.text.trim())
                    }
                    .addOnFailureListener {
                        if (done.isActive) done.resume(null)
                    }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        } finally {
            if (usable !== bitmap) usable.recycle()
        }
    }

    /** Reads and caches OCR text for an [ImageStore] image (preferring the full-resolution original). */
    suspend fun of(nameOrPath: String): String? = lock.withLock {
        val file = store.savedImageFile(nameOrPath) ?: return@withLock null
        val cache = cacheFile(file.name) ?: return@withLock null
        if (cache.isFile) return@withLock runCatching { cache.readText() }.getOrNull()
        val source = store.originalFile(file.name).takeIf { it.isFile } ?: file
        val bitmap = withContext(Dispatchers.IO) { decode(source) } ?: return@withLock null
        val text = try {
            read(bitmap)
        } finally {
            bitmap.recycle()
        } ?: return@withLock null
        withContext(Dispatchers.IO) {
            runCatching {
                cache.parentFile?.mkdirs()
                cache.writeText(text)
            }
        }
        text
    }

    /** Reads OCR text from an arbitrary image file (e.g. inside workspace) without caching under ImageStore. */
    suspend fun ofFile(file: File): String? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        val storedMatch = store.savedImageFile(file.absolutePath)
        if (storedMatch != null) return@withContext of(storedMatch.name)
        val bitmap = decode(file) ?: return@withContext null
        try {
            read(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun cacheFile(name: String): File? {
        val leaf = File(name).name
        return if (leaf.isNotBlank()) File(File(store.imagesDir, "text"), "$leaf.txt") else null
    }

    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val MAX_EDGE = 2_400

        @Volatile
        private var instance: ImageText? = null

        fun getInstance(context: Context): ImageText {
            return instance ?: synchronized(this) {
                instance ?: ImageText(ImageStore.getInstance(context)).also { instance = it }
            }
        }

        fun block(label: String, text: String): String =
            if (text.isBlank()) {
                "[No text was found in the image $label. The active model cannot see images, so its picture is not included.]"
            } else {
                "[Text read from the image $label on the device, because the active model cannot see images. " +
                    "Layout, pictures and colors are not included.]\n$text"
            }
    }
}
