package com.bit.util

import android.net.Uri

/**
 * Composer file & image attachments ported from AndroidHarness [FileAttachments].
 * Text-like files and extracted Office/PDF text up to [INLINE_CHAR_LIMIT] ride inline
 * in fenced blocks (and collapse into compact UI chips inside user bubbles); binaries,
 * scanned PDFs, and oversized files stream to `.bit/attachments/` inside the active
 * workspace so shell/Python/document tools can inspect them directly.
 */
object FileAttachments {

    const val INLINE_CHAR_LIMIT = 32_000
    const val IMAGE_BYTE_LIMIT = 64L * 1024 * 1024
    const val WORKSPACE_ATTACHMENTS_DIR = ".bit/attachments"

    data class Block(
        val name: String,
        val mime: String,
        val sizeLabel: String,
        val workspacePath: String? = null
    )

    data class SentFile(val block: Block, val raw: String)

    data class FileAttachment(
        val id: String,
        val name: String,
        val mime: String,
        val sizeLabel: String,
        val inlineText: String?,
        val workspacePath: String?,
        val sourceUri: Uri? = null,
        val pageCount: Int? = null
    )

    data class ImageAttachment(
        val id: String,
        val name: String,
        val mime: String,
        val storedFileName: String,
        val storedFilePath: String,
        val workspacePath: String? = null,
        val width: Int? = null,
        val height: Int? = null,
        val bytes: Long? = null
    )

    private val headerRegex = Regex("^\\[Attached file: (.+?) \\((.+?), (.+?)\\)](.*)$")
    private val imageHeaderRegex = Regex("^\\[Attached image (.+?) saved into the workspace at (.+?);.*]$")

    fun header(name: String, mime: String, sizeLabel: String) =
        "[Attached file: $name ($mime, $sizeLabel)]"

    fun inlineBlock(name: String, mime: String, sizeLabel: String, content: String, lang: String?): String =
        buildString {
            appendLine(header(name, mime, sizeLabel))
            append("```")
            appendLine(lang ?: "")
            appendLine(content.trimEnd('\n'))
            append("```")
        }

    fun workspaceNote(name: String, mime: String, sizeLabel: String, path: String): String =
        "${header(name, mime, sizeLabel)} saved into the workspace at $path; " +
            "inspect it with shell or workspace document tools (workspace_read_document, workspace_read_pdf, python, unzip, file) as needed."

    fun imageWorkspaceNote(name: String, path: String): String =
        "[Attached image $name saved into the workspace at $path; open that file with read_image or shell tools (tesseract, python) when you need to read or process it.]"

    fun block(file: FileAttachment): String =
        file.inlineText?.let { inlineBlock(file.name, file.mime, file.sizeLabel, it, langFor(file.name)) }
            ?: workspaceNote(file.name, file.mime, file.sizeLabel, file.workspacePath.orEmpty())

    fun buildMessageSuffix(files: List<FileAttachment>): String =
        files.joinToString("\n\n", transform = ::block)

    fun buildImageWorkspaceNotes(images: List<ImageAttachment>): String =
        images.mapNotNull { img ->
            img.workspacePath?.takeIf { it.isNotBlank() }?.let { path -> imageWorkspaceNote(img.name, path) }
        }.joinToString("\n")

    /** Splits a user message into visible prose plus compact attachment chips for UI rendering. */
    fun splitForDisplay(text: String): Pair<String, List<Block>> =
        splitForEdit(text).let { (cleaned, files) -> cleaned to files.map { it.block } }

    fun splitForEdit(text: String): Pair<String, List<SentFile>> {
        val files = mutableListOf<SentFile>()
        val cleaned = StringBuilder()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val imgMatch = imageHeaderRegex.find(lines[i].trim())
            if (imgMatch != null) {
                val (name, path) = imgMatch.destructured
                files += SentFile(Block(name, "image/*", "Workspace copy", workspacePath = path), lines[i])
                i++
                continue
            }
            val match = headerRegex.find(lines[i])
            if (match == null) {
                cleaned.appendLine(lines[i])
                i++
                continue
            }
            val (name, mime, size, trailing) = match.destructured
            val start = i
            val wsPath = Regex("""saved into the workspace at (\S+?);""").find(trailing)?.groupValues?.getOrNull(1)
            if (i + 1 < lines.size && lines[i + 1].startsWith("```")) {
                var j = i + 2
                while (j < lines.size && lines[j] != "```") j++
                i = if (j < lines.size) j + 1 else lines.size
            } else {
                i++
            }
            files += SentFile(Block(name, mime, size, workspacePath = wsPath), lines.subList(start, i).joinToString("\n"))
        }
        return cleaned.toString().trimEnd() to files
    }

    fun rejoin(text: String, blocks: List<String>): String {
        val suffix = blocks.filter { it.isNotBlank() }.joinToString("\n\n")
        return when {
            suffix.isEmpty() -> text
            text.isBlank() -> suffix
            else -> "$text\n\n$suffix"
        }
    }

    private val textMimes = setOf(
        "application/json", "application/xml", "application/javascript",
        "application/x-yaml", "application/yaml", "application/toml",
        "application/sql", "application/x-sh", "image/svg+xml"
    )

    private val officeDocMimes = setOf(
        DocumentParser.MimeTypes.DOCX,
        DocumentParser.MimeTypes.XLSX,
        DocumentParser.MimeTypes.PPTX,
        DocumentParser.MimeTypes.EPUB,
        DocumentParser.MimeTypes.ODT
    )

    private val officeDocExtensions = setOf("docx", "xlsx", "pptx", "epub", "odt")

    private val textExtensions = setOf(
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "json", "md", "markdown",
        "txt", "csv", "tsv", "log", "xml", "yml", "yaml", "sh", "bash", "zsh",
        "gradle", "properties", "toml", "ini", "cfg", "conf", "sql", "html", "htm",
        "css", "scss", "rs", "c", "h", "cpp", "hpp", "go", "rb", "php", "swift",
        "dart", "lua", "pl", "bat", "ps1", "gitignore", "env", "lock"
    )

    fun isPdf(name: String, mime: String?): Boolean =
        mime.equals(DocumentParser.MimeTypes.PDF, ignoreCase = true) ||
            mime?.contains("pdf", ignoreCase = true) == true ||
            name.endsWith(".pdf", ignoreCase = true)

    fun isOfficeDocument(name: String, mime: String?): Boolean {
        if (mime != null && mime.lowercase() in officeDocMimes) return true
        return name.substringAfterLast('.', "").lowercase() in officeDocExtensions
    }

    fun isTextLike(name: String, mime: String?): Boolean {
        if (mime != null) {
            if (mime.startsWith("text/", ignoreCase = true)) return true
            if (mime.lowercase() in textMimes) return true
            if (mime.startsWith("image/", ignoreCase = true) ||
                mime.startsWith("audio/", ignoreCase = true) ||
                mime.startsWith("video/", ignoreCase = true)
            ) return false
        }
        return name.substringAfterLast('.', "").lowercase() in textExtensions
    }

    fun langFor(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf", "docx", "pptx", "epub", "odt" -> "text"
            "xlsx" -> "tsv"
            "kt", "kts" -> "kotlin"
            "py" -> "python"
            "js" -> "javascript"
            "ts" -> "typescript"
            "rb" -> "ruby"
            "rs" -> "rust"
            "sh", "bash", "zsh" -> "bash"
            "yml", "yaml" -> "yaml"
            "md", "markdown" -> "markdown"
            in setOf("java", "json", "xml", "html", "css", "go", "sql", "c", "cpp", "h") -> ext
            else -> null
        }
    }

    fun humanBytes(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
        bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
        else -> "$bytes B"
    }
}
