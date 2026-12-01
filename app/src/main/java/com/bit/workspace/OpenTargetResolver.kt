package com.bit.workspace

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Canonical, run-scoped target descriptor passed whenever the user taps any file link,
 * artifact, inline reference, edited-files row, diff item, or preview action.
 */
data class OpenTarget(
    val chatId: String? = null,
    val runId: String? = null,
    val workspaceId: String? = null,
    val relativePath: String,
    val line: Int? = null
)

enum class OpenTargetCategory {
    WEB_HTML,
    APK,
    IMAGE,
    SVG,
    GIF,
    VIDEO,
    AUDIO,
    PDF,
    MARKDOWN,
    CODE,
    STRUCTURED_DATA,
    SPREADSHEET,
    ARCHIVE,
    FONT,
    BINARY
}

sealed interface OpenTargetResolution {
    data class Resolved(
        val target: OpenTarget,
        val file: File,
        val canonicalRelativePath: String,
        val category: OpenTargetCategory,
        val mimeType: String,
        val line: Int?,
        val webAssetUrl: String? = null
    ) : OpenTargetResolution

    data class Missing(
        val target: OpenTarget,
        val displayPath: String,
        val workspaceRoot: File?,
        val suggestions: List<String>
    ) : OpenTargetResolution

    data class InvalidScope(
        val target: OpenTarget,
        val reason: String
    ) : OpenTargetResolution
}

/**
 * Single pure, unit-testable resolver binding file opens strictly to the target run's workspace.
 */
object OpenTargetResolver {

    const val ASSET_HOST = "appassets.bit.local"
    const val ASSET_BASE_URL = "https://$ASSET_HOST/ws"

    private val CODE_EXTENSIONS = setOf(
        "kt", "kts", "java", "py", "js", "mjs", "cjs", "jsx", "ts", "tsx",
        "c", "h", "cc", "cpp", "hpp", "rs", "go", "rb", "php", "swift",
        "sh", "bash", "zsh", "fish", "ps1", "bat", "cmd",
        "css", "scss", "less", "sql", "xml", "gradle", "properties",
        "txt", "log", "env", "gitignore", "dockerfile", "makefile", "diff", "patch"
    )
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "heic", "heif", "ico")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp")
    private val AUDIO_EXTENSIONS = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus")
    private val STRUCTURED_EXTENSIONS = setOf("json", "yaml", "yml", "toml")
    private val SPREADSHEET_EXTENSIONS = setOf("csv", "tsv")
    private val ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "jar", "aar")
    private val FONT_EXTENSIONS = setOf("ttf", "otf", "woff", "woff2")

    fun parsePathAndLine(rawInput: String): Pair<String, Int?> {
        var cleaned = rawInput.trim().trim('"', '\'', '`')
        if (cleaned.startsWith("file://", ignoreCase = true)) {
            val withoutScheme = cleaned.removePrefix("file://").removePrefix("file:")
            cleaned = runCatching {
                URLDecoder.decode(withoutScheme, StandardCharsets.UTF_8.name())
            }.getOrDefault(withoutScheme)
        }
        cleaned = cleaned.replace('\\', '/')
        val fragmentIdx = cleaned.indexOf("#L")
        if (fragmentIdx > 0) {
            val linePart = cleaned.substring(fragmentIdx + 2).takeWhile { it.isDigit() }.toIntOrNull()
            return cleaned.substring(0, fragmentIdx) to linePart
        }
        val colonIdx = cleaned.lastIndexOf(':')
        if (colonIdx > 1) {
            val tail = cleaned.substring(colonIdx + 1)
            val linePart = tail.substringBefore(':').toIntOrNull()
            if (linePart != null && linePart > 0) {
                return cleaned.substring(0, colonIdx) to linePart
            }
        }
        return cleaned to null
    }

    fun resolve(
        target: OpenTarget,
        workspaceRoot: File?,
        extraAllowedDirs: List<File> = emptyList()
    ): OpenTargetResolution {
        val (parsedPath, parsedLine) = parsePathAndLine(target.relativePath)
        val effectiveLine = target.line ?: parsedLine
        val normalizedInput = parsedPath.trim()
        if (normalizedInput.isBlank()) {
            return OpenTargetResolution.InvalidScope(target, "Empty target path")
        }

        val canonicalRoot = workspaceRoot?.let { runCatching { it.canonicalFile }.getOrNull() }

        // Handle sandbox paths mounted inside PRoot (/workspace/...) as workspace-relative.
        val wsRelativeInput = when {
            normalizedInput == "/workspace" -> "."
            normalizedInput.startsWith("/workspace/") -> normalizedInput.removePrefix("/workspace/")
            else -> normalizedInput
        }

        val candidate = File(wsRelativeInput)
        val resolvedFile: File
        val canonicalRelative: String

        if (candidate.isAbsolute) {
            val canonCandidate = runCatching { candidate.canonicalFile }.getOrNull()
                ?: return OpenTargetResolution.InvalidScope(target, "Invalid path: $normalizedInput")

            if (canonicalRoot != null && isInsideDir(canonCandidate, canonicalRoot)) {
                resolvedFile = canonCandidate
                canonicalRelative = canonicalRoot.toURI().relativize(canonCandidate.toURI()).path
                    .trimStart('/')
                    .ifBlank { canonCandidate.name }
            } else {
                // Reject paths explicitly pointing inside a DIFFERENT workspace's files dir.
                val workspacesMarker = "/workspaces/"
                val pathNorm = canonCandidate.path.replace('\\', '/')
                if (pathNorm.contains(workspacesMarker)) {
                    val wsIdInPath = pathNorm.substringAfter(workspacesMarker).substringBefore('/')
                    if (!target.workspaceId.isNullOrBlank() && wsIdInPath != target.workspaceId) {
                        return OpenTargetResolution.InvalidScope(
                            target,
                            "Path belongs to another workspace ($wsIdInPath)"
                        )
                    }
                }
                val allowedExtra = extraAllowedDirs.any { dir ->
                    runCatching { dir.canonicalFile }.getOrNull()?.let { isInsideDir(canonCandidate, it) } == true
                }
                if (!allowedExtra && canonicalRoot != null) {
                    return OpenTargetResolution.InvalidScope(target, "Path outside active workspace")
                }
                resolvedFile = canonCandidate
                canonicalRelative = canonCandidate.name
            }
        } else {
            if (canonicalRoot == null) {
                return OpenTargetResolution.Missing(
                    target = target,
                    displayPath = wsRelativeInput,
                    workspaceRoot = null,
                    suggestions = emptyList()
                )
            }
            val joined = File(canonicalRoot, wsRelativeInput.removePrefix("./"))
            val canonJoined = runCatching { joined.canonicalFile }.getOrNull()
                ?: return OpenTargetResolution.InvalidScope(target, "Invalid path")
            if (!isInsideDir(canonJoined, canonicalRoot)) {
                return OpenTargetResolution.InvalidScope(target, "Path escapes workspace boundary")
            }
            resolvedFile = canonJoined
            canonicalRelative = canonJoined.relativeTo(canonicalRoot).path.replace('\\', '/')
        }

        if (!resolvedFile.exists() || !resolvedFile.isFile) {
            val suggestions = if (canonicalRoot != null && canonicalRoot.exists()) {
                findNameSuggestions(canonicalRoot, File(wsRelativeInput).name)
            } else emptyList()
            return OpenTargetResolution.Missing(
                target = target,
                displayPath = canonicalRelative.ifBlank { wsRelativeInput },
                workspaceRoot = canonicalRoot,
                suggestions = suggestions
            )
        }

        val category = classify(resolvedFile.name, resolvedFile)
        val mime = mimeTypeFor(resolvedFile.name, category)
        val wsIdEncoded = encodePathSegments(target.workspaceId?.ifBlank { "default" } ?: "default")
        val webUrl = if (category == OpenTargetCategory.WEB_HTML) {
            "$ASSET_BASE_URL/$wsIdEncoded/${encodePathSegments(canonicalRelative)}"
        } else null

        return OpenTargetResolution.Resolved(
            target = target,
            file = resolvedFile,
            canonicalRelativePath = canonicalRelative,
            category = category,
            mimeType = mime,
            line = effectiveLine,
            webAssetUrl = webUrl
        )
    }

    fun classify(fileName: String, file: File? = null): OpenTargetCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        val lowerName = fileName.lowercase(Locale.US)
        return when {
            ext == "html" || ext == "htm" || ext == "xhtml" -> OpenTargetCategory.WEB_HTML
            ext == "apk" -> OpenTargetCategory.APK
            ext == "svg" -> OpenTargetCategory.SVG
            ext == "gif" -> OpenTargetCategory.GIF
            ext == "pdf" -> OpenTargetCategory.PDF
            ext == "md" || ext == "markdown" || ext == "mdx" -> OpenTargetCategory.MARKDOWN
            ext in IMAGE_EXTENSIONS -> OpenTargetCategory.IMAGE
            ext in VIDEO_EXTENSIONS -> OpenTargetCategory.VIDEO
            ext in AUDIO_EXTENSIONS -> OpenTargetCategory.AUDIO
            ext in STRUCTURED_EXTENSIONS -> OpenTargetCategory.STRUCTURED_DATA
            ext in SPREADSHEET_EXTENSIONS -> OpenTargetCategory.SPREADSHEET
            ext in ARCHIVE_EXTENSIONS -> OpenTargetCategory.ARCHIVE
            ext in FONT_EXTENSIONS -> OpenTargetCategory.FONT
            ext in CODE_EXTENSIONS || lowerName == "dockerfile" || lowerName == "makefile" -> OpenTargetCategory.CODE
            file != null && isMostlyText(file) -> OpenTargetCategory.CODE
            else -> OpenTargetCategory.BINARY
        }
    }

    fun mimeTypeFor(fileName: String, category: OpenTargetCategory = classify(fileName)): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "html", "htm", "xhtml" -> "text/html"
            "js", "mjs", "cjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "ico" -> "image/x-icon"
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "wasm" -> "application/wasm"
            "csv" -> "text/csv"
            "tsv" -> "text/tab-separated-values"
            "md", "markdown" -> "text/markdown"
            "xml" -> "application/xml"
            "zip" -> "application/zip"
            else -> when (category) {
                OpenTargetCategory.CODE, OpenTargetCategory.MARKDOWN, OpenTargetCategory.STRUCTURED_DATA -> "text/plain"
                else -> "application/octet-stream"
            }
        }
    }

    private fun isMostlyText(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val len = file.length()
        if (len == 0L) return true
        return runCatching {
            val buf = ByteArray(minOf(len, 1024L).toInt())
            file.inputStream().use { it.read(buf) }
            !buf.any { it == 0.toByte() }
        }.getOrDefault(false)
    }

    private fun isInsideDir(child: File, root: File): Boolean {
        val childPath = child.path
        val rootPath = root.path
        return childPath == rootPath || childPath.startsWith(rootPath + File.separator)
    }

    private fun encodePathSegments(path: String): String {
        return path.split('/').filter { it.isNotEmpty() }.joinToString("/") { seg ->
            URLEncoder.encode(seg, StandardCharsets.UTF_8.name()).replace("+", "%20")
        }
    }

    private fun findNameSuggestions(root: File, targetName: String): List<String> {
        if (targetName.isBlank()) return emptyList()
        val needle = targetName.lowercase(Locale.US)
        val stem = needle.substringBeforeLast('.')
        val matches = ArrayList<String>(5)
        fun walk(dir: File, depth: Int) {
            if (depth > 5 || matches.size >= 5) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                val n = child.name
                if (n == ".git" || n == "node_modules" || n == ".gradle" || n == "build") continue
                if (child.isDirectory) {
                    walk(child, depth + 1)
                } else {
                    val lower = n.lowercase(Locale.US)
                    if (lower == needle || (stem.length >= 2 && lower.contains(stem))) {
                        matches += child.relativeTo(root).path.replace('\\', '/')
                        if (matches.size >= 5) return
                    }
                }
            }
        }
        walk(root, 0)
        return matches
    }
}
