package me.rerere.workspace

import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name

class WorkspaceFileSystem(
    private val config: WorkspaceConfig = WorkspaceConfig(),
) {
    fun list(root: File, path: String = ""): List<WorkspaceFileEntry> {
        val dir = resolvePath(root, path)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            .orEmpty()
            .filter { !it.name.startsWith(".l2s.") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .take(config.maxListEntries)
            .map { it.toEntry(root) }
    }

    fun readText(root: File, path: String, charset: Charset = StandardCharsets.UTF_8): String {
        val file = resolvePath(root, path)
        require(file.exists()) { "File does not exist: $path" }
        require(file.isFile) { "Path is not a file: $path" }
        require(file.length() <= config.maxReadBytes) {
            "File is too large to read: ${file.length()} bytes"
        }
        return file.readText(charset)
    }

    fun writeText(
        root: File,
        path: String,
        text: String,
        overwrite: Boolean = true,
        charset: Charset = StandardCharsets.UTF_8,
    ): WorkspaceFileEntry {
        val bytes = text.toByteArray(charset)
        require(bytes.size <= config.maxWriteBytes) {
            "Content is too large to write: ${bytes.size} bytes"
        }
        val file = resolvePath(root, path)
        require(!file.exists() || overwrite) { "File already exists: $path" }
        require(!file.exists() || file.isFile) { "Path is not a file: $path" }
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file.toEntry(root)
    }

    fun importBytes(root: File, path: String, inputStream: InputStream): WorkspaceFileEntry {
        val file = resolvePath(root, path)
        file.parentFile?.mkdirs()
        val target = if (!file.exists()) file else resolveConflict(file)
        inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        return target.toEntry(root)
    }

    private fun resolveConflict(file: File): File {
        val stem = file.nameWithoutExtension
        val ext = file.extension.let { if (it.isNotEmpty()) ".$it" else "" }
        var n = 1
        var candidate: File
        do { candidate = File(file.parentFile, "$stem ($n)$ext"); n++ } while (candidate.exists())
        return candidate
    }

    fun createFolder(root: File, path: String): WorkspaceFileEntry {
        require(path.isNotBlank() && path != ".") { "Cannot create root directory" }
        val dir = resolvePath(root, path)
        require(!dir.exists()) { "Directory or file already exists: $path" }
        require(dir.mkdirs()) { "Failed to create directory: $path" }
        return dir.toEntry(root)
    }

    fun delete(root: File, path: String, recursive: Boolean = false): Boolean {
        val trimmed = path.trim().replace('\\', '/').trimStart('/')
        require(trimmed.isNotBlank() && trimmed != ".") { "Refusing to delete workspace root" }
        val normalizedLower = trimmed.lowercase()
        require(normalizedLower != ".git" && !normalizedLower.startsWith(".git/")) {
            "Refusing to delete .git directory"
        }
        require(!normalizedLower.contains(".shadowgit")) {
            "Refusing to delete ShadowGit directory"
        }

        val file = resolvePath(root, path)
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return false

        // If it's a symlink, delete the link itself without following into target
        if (Files.isSymbolicLink(file.toPath())) {
            return Files.deleteIfExists(file.toPath())
        }

        return if (file.isDirectory) {
            require(recursive) { "Directory delete requires recursive = true" }
            file.deleteRecursively()
        } else {
            file.delete()
        }
    }

    fun move(root: File, source: String, target: String, overwrite: Boolean = false): WorkspaceFileEntry {
        require(source.isNotBlank() && source != ".") { "Refusing to move workspace root" }
        val sourceFile = resolvePath(root, source)
        val targetFile = resolvePath(root, target)
        require(sourceFile.exists()) { "Source does not exist: $source" }
        if (targetFile.exists()) {
            require(overwrite) { "Target already exists: $target" }
            if (targetFile.isDirectory) {
                targetFile.deleteRecursively()
            } else {
                targetFile.delete()
            }
        }
        targetFile.parentFile?.mkdirs()
        require(sourceFile.renameTo(targetFile)) {
            "Failed to move $source to $target"
        }
        return targetFile.toEntry(root)
    }

    fun glob(root: File, pattern: String, path: String = ""): List<WorkspaceFileEntry> {
        require(pattern.isNotBlank()) { "Glob pattern is required" }
        val start = resolvePath(root, path)
        require(start.exists()) { "Path does not exist: $path" }
        val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
        return walk(start) { paths ->
            paths
                .filter { Files.isRegularFile(it) || Files.isDirectory(it) }
                .filter { !it.toFile().name.startsWith(".l2s.") }
                .filter { matcher.matches(root.toPath().relativize(it).normalizeForMatch()) }
                .take(config.maxListEntries)
                .map { it.toFile().toEntry(root) }
                .toList()
        }
    }

    fun grep(
        root: File,
        query: String,
        path: String = "",
        regex: Boolean = false,
        ignoreCase: Boolean = true,
        includeGlob: String? = null,
    ): List<WorkspaceSearchMatch> {
        require(query.isNotBlank()) { "Search query is required" }
        val start = resolvePath(root, path)
        require(start.exists()) { "Path does not exist: $path" }
        val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
        val matcher = if (regex) Regex(query, options) else Regex(Regex.escape(query), options)
        val includeMatcher = includeGlob
            ?.takeIf { it.isNotBlank() }
            ?.let { FileSystems.getDefault().getPathMatcher("glob:$it") }

        val results = mutableListOf<WorkspaceSearchMatch>()
        walk(start) { paths ->
            paths
                .filter { Files.isRegularFile(it) }
                .filter { !it.toFile().name.startsWith(".l2s.") }
                .forEach { path ->
                    if (results.size >= config.maxSearchResults) return@forEach
                    if (includeMatcher != null &&
                        !includeMatcher.matches(root.toPath().relativize(path).normalizeForMatch())
                    ) {
                        return@forEach
                    }
                    val file = path.toFile()
                    if (file.length() > config.maxReadBytes) return@forEach
                    file.useLines(StandardCharsets.UTF_8) { lines ->
                        lines.forEachIndexed { index, line ->
                            if (results.size >= config.maxSearchResults) return@useLines
                            if (matcher.containsMatchIn(line)) {
                                results += WorkspaceSearchMatch(
                                    path = file.relativePath(root),
                                    line = index + 1,
                                    text = line,
                                )
                            }
                        }
                    }
                }
        }
        return results
    }

    private fun <T> walk(start: File, block: (Sequence<Path>) -> T): T =
        Files.walk(start.toPath()).use { stream ->
            block(stream.iterator().asSequence())
        }

    private fun resolvePath(root: File, path: String): File {
        root.mkdirs()
        val raw = path.trim()
        require(!raw.contains('\u0000')) { "Path contains invalid character" }
        require(!raw.startsWith("~")) { "Tilde path is not permitted: $path" }

        val rootRealPath = try {
            root.toPath().toRealPath()
        } catch (e: Exception) {
            root.canonicalFile.toPath()
        }

        val normalized = raw
            .replace('\\', '/')
            .trimStart('/')
            .ifBlank { "." }

        val targetFile = if (normalized == ".") {
            root.canonicalFile
        } else {
            val candidate = File(normalized)
            if (candidate.isAbsolute) {
                candidate
            } else {
                File(root, normalized)
            }
        }

        // Walk up to nearest existing parent for realPath resolution
        var checkFile: File? = targetFile
        while (checkFile != null && !checkFile.exists()) {
            checkFile = checkFile.parentFile
        }
        val existingFile = checkFile ?: root
        val existingRealPath = try {
            existingFile.toPath().toRealPath()
        } catch (e: Exception) {
            existingFile.canonicalFile.toPath()
        }

        require(existingRealPath.startsWith(rootRealPath)) {
            "Path escapes workspace root: $path"
        }

        val canonicalTarget = targetFile.canonicalFile
        val canonicalRoot = root.canonicalFile
        require(canonicalTarget == canonicalRoot || canonicalTarget.path.startsWith(canonicalRoot.path + File.separator)) {
            "Path escapes workspace root: $path"
        }
        return canonicalTarget
    }

    fun resolve(root: File, path: String): File = resolvePath(root, path)

    private fun File.toEntry(root: File): WorkspaceFileEntry {
        val isSymlink = Files.isSymbolicLink(toPath())
        val isDir = isDirectory || (isSymlink && runCatching { Files.isDirectory(toPath()) }.getOrDefault(false))
        return WorkspaceFileEntry(
            path = relativePath(root),
            name = name,
            isDirectory = isDir,
            sizeBytes = if (!isDir) length() else 0L,
            updatedAt = lastModified(),
        )
    }

    private fun File.relativePath(root: File): String {
        val rootCanonical = root.canonicalFile
        val parentCanonical = (parentFile ?: rootCanonical).canonicalFile
        return File(parentCanonical, name).relativeTo(rootCanonical).path.replace(File.separatorChar, '/')
    }

    private fun Path.normalizeForMatch(): Path =
        FileSystems.getDefault().getPath(relativeToString())

    private fun Path.relativeToString(): String =
        joinToString("/") { it.name }
}
