package com.bit.skills

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.*
import java.util.Locale

/**
 * Ported from AndroidHarness PluginArchives.
 * Safely unpacks .zip and .tar.gz / .tgz plugin archives into a target folder,
 * preventing zip-slip path traversal and filtering out unsafe or oversize files.
 */
object PluginArchives {
    const val MAX_DOWNLOAD = 200L * 1024 * 1024 // 200 MiB
    const val MAX_UNPACKED = 512L * 1024 * 1024 // 512 MiB
    const val MAX_FILE = 64L * 1024 * 1024     // 64 MiB
    const val MAX_FILES = 20_000
    private const val MAX_ENTRIES = 200_000
    private const val MAX_DEPTH = 32

    val SKIPPED = setOf(".git", "node_modules", "__MACOSX", ".DS_Store", ".hg", ".svn", "__pycache__", ".venv", ".pytest_cache", ".gradle", ".idea")

    fun safePath(root: File, relative: String): File {
        val target = File(root, relative).canonicalFile
        val rootPath = root.canonicalPath
        require(target.path.startsWith(rootPath)) { "Path leaves destination directory: $relative" }
        return target
    }

    fun readLimited(input: InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        copyLimited(input, output, limit)
        return output.toByteArray()
    }

    fun copyLimited(input: InputStream, output: OutputStream, limit: Long, progress: (Long) -> Unit = {}): Long {
        val bytes = ByteArray(8192)
        var size = 0L
        while (true) {
            val count = input.read(bytes)
            if (count < 0) return size
            size += count
            require(size <= limit) { "Plugin file exceeds size limit ($limit bytes)." }
            output.write(bytes, 0, count)
            progress(size)
        }
    }

    private class Budget(val root: File) {
        var total = 0L
        var entries = 0
        var kept = 0
        val skipped = mutableListOf<String>()
        private val paths = mutableSetOf<String>()

        fun skip(name: String, reason: String): File? {
            if (skipped.size < 50) skipped += "$name ($reason)"
            return null
        }

        fun clean(name: String): String? {
            val cleaned = name.replace('\\', '/').removeSuffix("/").removePrefix("./")
            if (cleaned.isBlank() || '\u0000' in cleaned) return null
            return cleaned
        }

        fun target(name: String, directory: Boolean): File? {
            require(++entries <= MAX_ENTRIES) { "Archive has more than $MAX_ENTRIES entries." }
            val cleaned = clean(name) ?: return skip(name, "invalid path")
            val segments = cleaned.split('/')
            if (segments.any { it in SKIPPED }) return null
            if (segments.size > MAX_DEPTH) return skip(cleaned, "too deep")

            val file = runCatching { safePath(root, cleaned) }.getOrNull() ?: return skip(cleaned, "leaves folder")
            if (!paths.add(cleaned.lowercase(Locale.ROOT))) {
                return if (directory) file.takeIf { it.isDirectory } else skip(cleaned, "duplicate")
            }
            if (directory) {
                if (!file.mkdirs() && !file.isDirectory) return skip(cleaned, "conflicts with file")
                return file
            }
            if (file.exists() || !(file.parentFile!!.mkdirs() || file.parentFile!!.isDirectory)) {
                return skip(cleaned, "conflicting entry")
            }
            require(++kept <= MAX_FILES) { "Archive has more than $MAX_FILES files." }
            return file
        }

        fun write(name: String, size: Long, input: InputStream) {
            if (size > MAX_FILE) {
                skip(name, "larger than 64 MiB")
                return
            }
            val file = target(name, false) ?: return
            val limit = minOf(MAX_FILE, MAX_UNPACKED - total)
            try {
                file.outputStream().use { out -> total += copyLimited(input, out, limit) }
            } catch (e: Exception) {
                file.delete()
                skip(name, e.message ?: "write error")
            }
        }
    }

    /**
     * Extracts a .zip or .tar.gz/.tgz file into [destination].
     * Returns a list of skipped file notes.
     */
    fun extract(archive: File, destination: File): List<String> {
        require(archive.length() <= MAX_DOWNLOAD) { "Archive exceeds 200 MiB limit." }
        require(destination.mkdirs() || destination.isDirectory)
        val budget = Budget(destination)

        try {
            archive.inputStream().buffered().use { buffered ->
                buffered.mark(4)
                val magic = ByteArray(4)
                val n = buffered.read(magic)
                buffered.reset()

                when {
                    // ZIP magic header 'PK' (0x50, 0x4B)
                    n >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4b.toByte() -> {
                        ZipFile.builder().setFile(archive).get().use { zip ->
                            val entries = zip.entries
                            while (entries.hasMoreElements()) {
                                val entry = entries.nextElement()
                                if (entry.rawName.any { it == 0.toByte() }) continue
                                if (entry.isDirectory) {
                                    budget.target(entry.name, true)
                                } else {
                                    zip.getInputStream(entry).use { input ->
                                        budget.write(entry.name, entry.size, input)
                                    }
                                }
                            }
                        }
                    }
                    // GZIP magic header (0x1F, 0x8B)
                    n >= 2 && magic[0] == 0x1f.toByte() && magic[1] == 0x8b.toByte() -> {
                        TarArchiveInputStream(GzipCompressorInputStream(buffered)).use { tar ->
                            while (true) {
                                val entry = tar.nextTarEntry ?: break
                                if (entry.isDirectory) {
                                    budget.target(entry.name, true)
                                } else if (entry.isFile && !entry.isSparse) {
                                    budget.write(entry.name, entry.size, tar)
                                } else {
                                    budget.skip(entry.name, "unsupported tar entry")
                                }
                            }
                        }
                    }
                    else -> error("Unsupported archive type. Provide a .zip or .tar.gz archive.")
                }
            }
        } catch (e: Exception) {
            destination.deleteRecursively()
            throw e
        }
        return budget.skipped
    }
}
