package com.bit.agent.harness.tools

import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Handles atomic file writing using temporary files (.bit-write-*.tmp) and atomic renames.
 * Ensures half-written or interrupted writes never corrupt the destination file.
 */
object AtomicFileWriter {

    /**
     * Writes [content] to a temporary file (`.bit-write-*.tmp`) in the target file's parent directory,
     * and atomically replaces [target] using ATOMIC_MOVE with standard move fallback.
     */
    fun writeText(target: File, content: String, charset: Charset = Charsets.UTF_8) {
        val canonicalTarget = target.canonicalFile
        val parent = canonicalTarget.parentFile ?: target.parentFile
        parent?.mkdirs()
        val temp = File.createTempFile(".bit-write-", ".tmp", parent)
        try {
            temp.writeText(content, charset)
            try {
                Files.move(
                    temp.toPath(),
                    canonicalTarget.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Exception) {
                Files.move(
                    temp.toPath(),
                    canonicalTarget.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (e: Exception) {
            runCatching { temp.delete() }
            throw e
        }
    }
}
