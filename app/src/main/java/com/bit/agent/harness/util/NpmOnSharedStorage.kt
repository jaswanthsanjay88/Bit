package com.bit.agent.harness.util

import java.io.File

/**
 * Ported from AndroidHarness (MIT): npm cannot create bin-links (symlinks) on shared storage
 * (/storage/emulated/0), so `npm install` fails with EACCES. Append `--no-bin-links`
 * transparently on local installs when cwd is on shared storage, and attach an explanatory note.
 */
object NpmOnSharedStorage {
    private val SEGMENT_RE = Regex("""\bnpm\b[^;&|\n]*""")
    private val INSTALL_RE = Regex("""\bnpm\s+(?:install|i|ci)\b""")
    private val GLOBAL_RE = Regex("""(?:^|\s)(?:-g|--global|--location[=\s]+global)(?=\s|$)""")

    fun prepare(command: String, cwd: File?): Pair<String, String?> {
        if (cwd == null || !isSharedStorage(cwd)) return command to null
        if (!INSTALL_RE.containsMatchIn(command)) return command to null

        var changed = false
        val modified = SEGMENT_RE.replace(command) { segment ->
            val text = segment.value
            if (!INSTALL_RE.containsMatchIn(text) ||
                text.contains("--no-bin-links") ||
                GLOBAL_RE.containsMatchIn(text)
            ) {
                text
            } else {
                changed = true
                INSTALL_RE.replaceFirst(text, "$0 --no-bin-links")
            }
        }
        if (!changed) return command to null

        val note = "[note: workspace is on shared storage where symlinks are restricted; " +
            "automatically added --no-bin-links to npm install.]"
        return modified to note
    }

    private fun isSharedStorage(cwd: File): Boolean {
        val raw = cwd.path.replace('\\', '/')
        val abs = cwd.absolutePath.replace('\\', '/')
        return raw == "/storage/emulated/0" ||
            raw.startsWith("/storage/emulated/0/") ||
            abs == "/storage/emulated/0" ||
            abs.startsWith("/storage/emulated/0/")
    }
}
