package com.bit.browser

import android.content.Context
import com.bit.workspace.WorkspacePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class WebTargetType {
    LOCAL_SERVER,
    WORKSPACE_HTML,
    CHAT_LINK,
}

data class WebPreviewTarget(
    val type: WebTargetType,
    val title: String,
    val subtitle: String,
    val urlOrPath: String,
    val isLive: Boolean = false,
)

object WebResourceExtractor {

    private val markdownLinkRegex = Regex("""\[([^\]]+)\]\((https?://[^\)\s]+|localhost:[^\)\s]+|127\.0\.0\.1:[^\)\s]+|preview:[^\)\s]+)\)""", RegexOption.IGNORE_CASE)
    private val rawUrlRegex = Regex("""\b(https?://[a-zA-Z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+)\b""", RegexOption.IGNORE_CASE)
    private val bareLocalUrlRegex = Regex("""(?<![\w/:.])((?:localhost|127\.0\.0\.1):\d{1,5}(?!\d)(?:/[^\s`"<>]*)?)""", RegexOption.IGNORE_CASE)

    /**
     * Extract all unique URLs found in text (both markdown links and bare URLs).
     */
    fun extractUrls(text: String): List<String> {
        val urls = mutableListOf<String>()
        markdownLinkRegex.findAll(text).forEach { match ->
            urls += match.groupValues[2]
        }
        rawUrlRegex.findAll(text).forEach { match ->
            urls += match.groupValues[1]
        }
        bareLocalUrlRegex.findAll(text).forEach { match ->
            val matchUrl = match.groupValues[1]
            if (urls.none { it.contains(matchUrl) }) {
                urls += "http://$matchUrl"
            }
        }
        return urls.distinct()
    }

    /**
     * Finds all HTML and SVG files inside the active workspace directory.
     */
    suspend fun findWorkspaceHtmlFiles(context: Context): List<File> = withContext(Dispatchers.IO) {
        val root = try {
            WorkspacePaths.root(context)
        } catch (_: Exception) {
            null
        } ?: return@withContext emptyList()

        if (!root.exists() || !root.isDirectory) return@withContext emptyList()

        val results = mutableListOf<File>()
        fun scanDir(dir: File, depth: Int) {
            if (depth > 4) return
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (f.isDirectory) {
                    if (!f.name.startsWith(".") && f.name != "node_modules" && f.name != "references") {
                        scanDir(f, depth + 1)
                    }
                } else if (f.isFile) {
                    val name = f.name.lowercase()
                    if (name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".svg")) {
                        results.add(f)
                    }
                }
            }
        }
        scanDir(root, 0)
        results.sortedByDescending { it.lastModified() }
    }
}
