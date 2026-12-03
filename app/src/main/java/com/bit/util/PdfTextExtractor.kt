package com.bit.util

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.InflaterInputStream

/**
 * Multi-tier PDF text extraction ported from AndroidHarness [PdfTextExtractor] and combined
 * with BIT's PDFBox-Android parser:
 * 1. Android 15+ (API 35+) native [android.graphics.pdf.PdfRenderer.Page.textContents].
 * 2. PDFBox-Android (page-by-page with page markers and pageCount) on API < 35 or fallback.
 * 3. Pure-Kotlin Flate stream operator parser (`BT`..`ET`, `Tj`, `TJ`) for JVM unit tests or fallback.
 * Returns null if no readable text could be extracted (e.g. scanned image-only PDF).
 */
object PdfTextExtractor {

    const val MAX_CHARS = FileAttachments.INLINE_CHAR_LIMIT
    const val MAX_PAGES = 30

    @Volatile
    private var pdfBoxInitialized = false

    data class ExtractionResult(
        val text: String,
        val pageCount: Int
    )

    fun extract(bytes: ByteArray, context: Context? = null, maxChars: Int = MAX_CHARS): ExtractionResult? {
        if (bytes.size < 8) return null
        val header = String(bytes, 0, minOf(bytes.size, 1024), StandardCharsets.US_ASCII)
        if (!header.contains("%PDF-")) return null

        val isAndroidRuntime = System.getProperty("java.vm.name")?.contains("Dalvik", ignoreCase = true) == true
        if (isAndroidRuntime && Build.VERSION.SDK_INT >= 35) {
            val nativeResult = runCatching { extractWithPdfRenderer(bytes, maxChars) }.getOrNull()
            if (nativeResult != null && nativeResult.text.isNotBlank()) {
                return nativeResult
            }
        }

        if (isAndroidRuntime && context != null) {
            val pdfBoxResult = runCatching { extractWithPdfBox(bytes, context, maxChars) }.getOrNull()
            if (pdfBoxResult != null && pdfBoxResult.text.isNotBlank()) {
                return pdfBoxResult
            }
        }

        val streamResult = runCatching { extractFromStreams(bytes, maxChars) }.getOrNull()
        if (streamResult != null && streamResult.text.isNotBlank()) {
            return streamResult
        }

        return null
    }

    fun extract(stream: InputStream, context: Context? = null, maxChars: Int = MAX_CHARS): ExtractionResult? {
        val bytes = stream.use { it.readBytes() }
        return extract(bytes, context, maxChars)
    }

    private fun extractWithPdfRenderer(bytes: ByteArray, maxChars: Int): ExtractionResult? {
        var tempFile: File? = null
        try {
            tempFile = File.createTempFile("pdf_extract_", ".pdf")
            tempFile.writeBytes(bytes)

            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use { descriptor ->
                val renderer = android.graphics.pdf.PdfRenderer(descriptor)
                renderer.use { pdfRenderer ->
                    val totalPages = pdfRenderer.pageCount
                    val pagesToProcess = minOf(totalPages, MAX_PAGES)
                    val sb = StringBuilder()

                    for (pageIdx in 0 until pagesToProcess) {
                        val page = pdfRenderer.openPage(pageIdx)
                        try {
                            val pageText = page.textContents.joinToString("") { it.text }.trim()
                            if (pageText.isNotEmpty()) {
                                if (sb.isNotEmpty()) sb.append("\n\n")
                                sb.append("--- Page ${pageIdx + 1} ---\n")
                                sb.append(pageText)
                            }
                        } finally {
                            page.close()
                        }
                        if (sb.length >= maxChars) break
                    }

                    val finalString = sb.toString().trim()
                    return if (finalString.isNotBlank()) {
                        ExtractionResult(finalString.take(maxChars), totalPages)
                    } else null
                }
            }
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    internal fun extractWithPdfBox(bytes: ByteArray, context: Context, maxChars: Int): ExtractionResult? {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
        ByteArrayInputStream(bytes).use { input ->
            PDDocument.load(input).use { doc ->
                val totalPages = doc.numberOfPages.coerceAtLeast(1)
                val pagesToProcess = minOf(totalPages, MAX_PAGES)
                val stripper = PDFTextStripper()
                val sb = StringBuilder()
                for (pageNum in 1..pagesToProcess) {
                    stripper.startPage = pageNum
                    stripper.endPage = pageNum
                    val pageText = stripper.getText(doc)?.trim().orEmpty()
                    if (pageText.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append("\n\n")
                        if (totalPages > 1) {
                            sb.append("--- Page $pageNum ---\n")
                        }
                        sb.append(pageText)
                    }
                    if (sb.length >= maxChars) break
                }
                val finalString = sb.toString().trim()
                return if (finalString.isNotBlank()) {
                    ExtractionResult(finalString.take(maxChars), totalPages)
                } else null
            }
        }
    }

    internal fun extractFromStreams(bytes: ByteArray, maxChars: Int = MAX_CHARS): ExtractionResult? {
        val streams = findStreams(bytes)
        if (streams.isEmpty()) return null

        val sb = StringBuilder()
        var pageNum = 1

        for (streamBytes in streams) {
            val text = parseContentStream(streamBytes)
            if (text.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append("--- Page $pageNum ---\n")
                sb.append(text)
                pageNum++
            }
            if (sb.length >= maxChars || pageNum > MAX_PAGES) break
        }

        val finalString = sb.toString().trim()
        return if (finalString.isNotBlank()) {
            ExtractionResult(finalString.take(maxChars), maxOf(1, pageNum - 1))
        } else null
    }

    private fun findStreams(data: ByteArray): List<ByteArray> {
        val results = mutableListOf<ByteArray>()
        var index = 0
        val streamTag = "stream".toByteArray(StandardCharsets.US_ASCII)
        val endstreamTag = "endstream".toByteArray(StandardCharsets.US_ASCII)

        while (index < data.size) {
            val streamStart = indexOf(data, streamTag, index)
            if (streamStart == -1) break

            var bodyStart = streamStart + streamTag.size
            if (bodyStart < data.size && data[bodyStart] == '\r'.code.toByte()) bodyStart++
            if (bodyStart < data.size && data[bodyStart] == '\n'.code.toByte()) bodyStart++

            val streamEnd = indexOf(data, endstreamTag, bodyStart)
            if (streamEnd == -1) break

            val dictHeaderStart = maxOf(0, streamStart - 400)
            val headerText = String(data, dictHeaderStart, streamStart - dictHeaderStart, StandardCharsets.ISO_8859_1)
            val isFlate = headerText.contains("/FlateDecode")
            val explicitLength = Regex("/Length\\s+(\\d+)").find(headerText)?.groupValues?.get(1)?.toIntOrNull()

            var actualEnd = streamEnd
            if (explicitLength != null && bodyStart + explicitLength <= data.size) {
                actualEnd = bodyStart + explicitLength
            } else {
                if (actualEnd > bodyStart && data[actualEnd - 1] == '\n'.code.toByte()) actualEnd--
                if (actualEnd > bodyStart && data[actualEnd - 1] == '\r'.code.toByte()) actualEnd--
            }

            val rawStream = data.copyOfRange(bodyStart, actualEnd)
            val decompressed = if (isFlate) inflateSafely(rawStream) else rawStream
            if (decompressed != null && decompressed.isNotEmpty()) {
                results.add(decompressed)
            }
            index = streamEnd + endstreamTag.size
        }
        return results
    }

    private fun inflateSafely(deflated: ByteArray): ByteArray? {
        val zlib = runCatching {
            val inflater = java.util.zip.Inflater(false)
            InflaterInputStream(ByteArrayInputStream(deflated), inflater).use { it.readBytesLimited(512_000) }
        }.getOrNull()
        if (zlib != null && zlib.isNotEmpty()) return zlib

        return runCatching {
            val inflater = java.util.zip.Inflater(true)
            InflaterInputStream(ByteArrayInputStream(deflated), inflater).use { it.readBytesLimited(512_000) }
        }.getOrNull()
    }

    private fun InputStream.readBytesLimited(maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        var n: Int
        while (read(buffer).also { n = it } != -1) {
            out.write(buffer, 0, n)
            total += n
            if (total >= maxBytes) break
        }
        return out.toByteArray()
    }

    internal fun parseContentStream(streamBytes: ByteArray): String {
        val streamText = String(streamBytes, StandardCharsets.ISO_8859_1)
        val sb = StringBuilder()

        var inTextObject = false
        var i = 0
        val len = streamText.length

        while (i < len) {
            if (!inTextObject) {
                if (streamText.startsWith("BT", i) && isDelimiter(streamText.getOrNull(i - 1)) && isDelimiter(streamText.getOrNull(i + 2))) {
                    inTextObject = true
                    i += 2
                    continue
                }
            } else {
                if (streamText.startsWith("ET", i) && isDelimiter(streamText.getOrNull(i - 1)) && isDelimiter(streamText.getOrNull(i + 2))) {
                    inTextObject = false
                    sb.append('\n')
                    i += 2
                    continue
                }
            }

            if (!inTextObject) {
                i++
                continue
            }

            val c = streamText[i]
            if (c == '(') {
                val (str, nextIdx) = readPdfString(streamText, i)
                i = nextIdx
                val op = peekOperator(streamText, i)
                if (op == "Tj" || op == "'" || op == "\"") {
                    sb.append(str)
                    if (op == "'" || op == "\"") sb.append('\n')
                }
                continue
            }
            if (c == '<' && i + 1 < len && streamText[i + 1] != '<') {
                val (str, nextIdx) = readPdfHexString(streamText, i)
                i = nextIdx
                val op = peekOperator(streamText, i)
                if (op == "Tj" || op == "'" || op == "\"") {
                    sb.append(str)
                    if (op == "'" || op == "\"") sb.append('\n')
                }
                continue
            }
            if (c == '[') {
                val (arrText, nextIdx) = readPdfArray(streamText, i)
                i = nextIdx
                if (peekOperator(streamText, i) == "TJ") {
                    sb.append(arrText)
                }
                continue
            }
            if (streamText.startsWith("T*", i) && isDelimiter(streamText.getOrNull(i - 1)) && isDelimiter(streamText.getOrNull(i + 2))) {
                sb.append('\n')
                i += 2
                continue
            }
            i++
        }
        return cleanExtractedText(sb.toString())
    }

    private fun readPdfString(text: String, start: Int): Pair<String, Int> {
        var depth = 1
        var idx = start + 1
        val sb = StringBuilder()
        while (idx < text.length && depth > 0) {
            val ch = text[idx]
            if (ch == '\\' && idx + 1 < text.length) {
                when (val next = text[idx + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    '(', ')', '\\' -> sb.append(next)
                    in '0'..'7' -> {
                        val octal = text.substring(idx + 1, minOf(idx + 4, text.length)).takeWhile { it in '0'..'7' }
                        sb.append((octal.toIntOrNull(8) ?: 0).toChar())
                        idx += octal.length + 1
                        continue
                    }
                    else -> sb.append(next)
                }
                idx += 2
                continue
            } else if (ch == '(') {
                depth++
                sb.append('(')
            } else if (ch == ')') {
                depth--
                if (depth > 0) sb.append(')')
            } else {
                sb.append(ch)
            }
            idx++
        }
        return sb.toString() to idx
    }

    private fun readPdfHexString(text: String, start: Int): Pair<String, Int> {
        var idx = start + 1
        val hex = StringBuilder()
        while (idx < text.length && text[idx] != '>') {
            val ch = text[idx]
            if (ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F') hex.append(ch)
            idx++
        }
        if (idx < text.length && text[idx] == '>') idx++

        val hexStr = hex.toString()
        val decoded = StringBuilder()
        var h = 0
        while (h < hexStr.length) {
            val b = if (h + 1 < hexStr.length) hexStr.substring(h, h + 2) else "${hexStr[h]}0"
            val charCode = b.toIntOrNull(16) ?: 0
            if (charCode in 32..126 || charCode == 10 || charCode == 13 || charCode == 9) {
                decoded.append(charCode.toChar())
            }
            h += 2
        }
        return decoded.toString() to idx
    }

    private fun readPdfArray(text: String, start: Int): Pair<String, Int> {
        var idx = start + 1
        val sb = StringBuilder()
        while (idx < text.length && text[idx] != ']') {
            val ch = text[idx]
            if (ch == '(') {
                val (str, next) = readPdfString(text, idx)
                sb.append(str)
                idx = next
            } else if (ch == '<' && idx + 1 < text.length && text[idx + 1] != '<') {
                val (str, next) = readPdfHexString(text, idx)
                sb.append(str)
                idx = next
            } else if (ch == '-' || ch in '0'..'9') {
                val numStr = StringBuilder()
                if (ch == '-') {
                    numStr.append('-')
                    idx++
                }
                while (idx < text.length && (text[idx] in '0'..'9' || text[idx] == '.')) {
                    numStr.append(text[idx])
                    idx++
                }
                val shift = numStr.toString().toDoubleOrNull() ?: 0.0
                if (shift < -150.0 && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            } else {
                idx++
            }
        }
        if (idx < text.length && text[idx] == ']') idx++
        return sb.toString() to idx
    }

    private fun peekOperator(text: String, start: Int): String {
        var idx = start
        while (idx < text.length && text[idx].isWhitespace()) idx++
        val op = StringBuilder()
        while (idx < text.length && !text[idx].isWhitespace() && text[idx] != '(' && text[idx] != '[' && text[idx] != '<') {
            op.append(text[idx])
            idx++
        }
        return op.toString()
    }

    private fun isDelimiter(c: Char?): Boolean =
        c == null || c.isWhitespace() || c == '/' || c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']'

    private fun indexOf(data: ByteArray, target: ByteArray, start: Int): Int {
        if (target.isEmpty()) return 0
        var i = start
        val limit = data.size - target.size
        while (i <= limit) {
            var match = true
            for (j in target.indices) {
                if (data[i + j] != target[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
            i++
        }
        return -1
    }

    private fun cleanExtractedText(raw: String): String =
        raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
}
