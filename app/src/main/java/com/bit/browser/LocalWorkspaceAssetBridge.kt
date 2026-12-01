package com.bit.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.WebResourceResponse
import android.widget.Toast
import androidx.core.content.FileProvider
import com.bit.workspace.OpenTargetResolver
import com.bit.workspace.WorkspacePaths
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/**
 * Intercepts HTTPS requests to `https://appassets.bit.local/ws/<wsId>/<relPath>` inside WebView
 * so local workspace HTML/ES-module apps load with proper MIME types and zero `file://` CORS blocks.
 * Also hosts a temporary loopback HTTP bridge (`127.0.0.1`) when handing a workspace HTML page
 * to an external Android browser.
 */
object LocalWorkspaceAssetBridge {

    fun shouldIntercept(uri: Uri?): Boolean {
        val u = uri ?: return false
        return u.host.equals(OpenTargetResolver.ASSET_HOST, ignoreCase = true)
    }

    fun interceptRequest(context: Context, uri: Uri?): WebResourceResponse? {
        val u = uri ?: return null
        if (!shouldIntercept(u)) return null
        val rawSegments = u.pathSegments ?: return null
        if (rawSegments.size < 2 || rawSegments[0] != "ws") return null

        val workspaceId = rawSegments[1]
        val relPath = rawSegments.drop(2).joinToString("/")
        val wsRoot = WorkspacePaths.rollbackRootOrNull(context, workspaceId)
            ?: WorkspacePaths.root(context, workspaceId)

        val canonRoot = runCatching { wsRoot.canonicalFile }.getOrNull() ?: return notFoundResponse()
        val candidate = if (relPath.isBlank()) File(canonRoot, "index.html") else File(canonRoot, relPath)
        val finalFile = when {
            candidate.isDirectory -> File(candidate, "index.html")
            else -> candidate
        }
        val canonTarget = runCatching { finalFile.canonicalFile }.getOrNull() ?: return notFoundResponse()
        val inside = canonTarget.path == canonRoot.path ||
            canonTarget.path.startsWith(canonRoot.path + File.separator)
        if (!inside || !canonTarget.exists() || !canonTarget.isFile) {
            return notFoundResponse()
        }

        val mime = OpenTargetResolver.mimeTypeFor(canonTarget.name)
        val encoding = if (mime.startsWith("text/") || mime == "application/javascript" ||
            mime == "application/json" || mime == "image/svg+xml"
        ) "UTF-8" else null

        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store"
        )
        return runCatching {
            WebResourceResponse(mime, encoding, 200, "OK", headers, BufferedInputStream(FileInputStream(canonTarget)))
        }.getOrElse { notFoundResponse() }
    }

    private fun notFoundResponse(): WebResourceResponse =
        WebResourceResponse(
            "text/plain",
            "UTF-8",
            404,
            "Not Found",
            emptyMap(),
            "Not Found".byteInputStream(StandardCharsets.UTF_8)
        )

    /**
     * Converts `https://appassets.bit.local/ws/<wsId>/<relPath>` back to a File on disk when
     * the user switches to Source view or Share.
     */
    fun resolveLocalHtmlFile(context: Context, url: String): File? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        return when {
            uri.scheme.equals("file", ignoreCase = true) -> uri.path?.let { File(it) }?.takeIf { it.exists() }
            shouldIntercept(uri) -> {
                val segs = uri.pathSegments ?: return null
                if (segs.size < 3 || segs[0] != "ws") return null
                val wsRoot = WorkspacePaths.rollbackRootOrNull(context, segs[1]) ?: WorkspacePaths.root(context, segs[1])
                val target = File(wsRoot, segs.drop(2).joinToString("/"))
                runCatching { target.canonicalFile }.getOrNull()?.takeIf {
                    (it.path.startsWith(wsRoot.canonicalPath + File.separator) || it.path == wsRoot.canonicalPath) && it.isFile
                }
            }
            else -> null
        }
    }

    private var activeServer: WorkspaceLoopbackServer? = null

    /**
     * Opens a workspace HTML file in the external browser via a scoped `127.0.0.1` loopback HTTP server
     * so relative scripts/styles load properly in Chrome/Custom Tabs.
     */
    fun openInExternalBrowser(context: Context, targetUrlOrPath: String, workspaceId: String?) {
        val localFile = resolveLocalHtmlFile(context, targetUrlOrPath)
            ?: File(targetUrlOrPath.removePrefix("file://")).takeIf { it.exists() && it.isFile }
        if (localFile != null) {
            val wsRoot = workspaceId?.let { WorkspacePaths.rollbackRootOrNull(context, it) }
                ?: localFile.parentFile
                ?: localFile
            val server = activeServer?.takeIf { it.rootDir.canonicalPath == wsRoot.canonicalPath }
                ?: run {
                    activeServer?.stop()
                    WorkspaceLoopbackServer(wsRoot).also {
                        it.start()
                        activeServer = it
                    }
                }
            val rel = runCatching {
                localFile.canonicalFile.relativeTo(wsRoot.canonicalFile).path.replace('\\', '/')
            }.getOrDefault(localFile.name)
            val httpUrl = "http://127.0.0.1:${server.port}/$rel"
            launchUrlIntent(context, httpUrl)
        } else {
            launchUrlIntent(context, targetUrlOrPath)
        }
    }

    private fun launchUrlIntent(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No browser app available", Toast.LENGTH_SHORT).show()
        }
    }

    fun uriForFile(context: Context, file: File): Uri {
        val exportFile = if (file.canonicalPath.startsWith(context.filesDir.canonicalPath) ||
            file.canonicalPath.startsWith(context.cacheDir.canonicalPath)
        ) {
            file
        } else {
            val cacheCopyDir = File(context.cacheDir, "shared_targets").apply { mkdirs() }
            val dest = File(cacheCopyDir, file.name)
            file.copyTo(dest, overwrite = true)
            dest
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exportFile)
    }

    fun installApk(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(settingsIntent)
            Toast.makeText(context, "Allow installing apps from BIT, then tap again", Toast.LENGTH_LONG).show()
            return@runCatching
        }
        val uri = uriForFile(context, apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    fun openWithExternalChooser(context: Context, file: File, mimeType: String) {
        try {
            val uri = uriForFile(context, file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(viewIntent, "Open ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No installed app can open ${file.name}", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not open file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        try {
            val uri = uriForFile(context, file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(send, "Share ${file.name}").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (e: Exception) {
            Toast.makeText(context, "Could not share file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareText(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            Intent.createChooser(send, "Share").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private class WorkspaceLoopbackServer(val rootDir: File) {
        private var serverSocket: ServerSocket? = null
        private val executor = Executors.newCachedThreadPool()
        @Volatile private var running = false
        var port: Int = 0
            private set

        fun start() {
            val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            port = ss.localPort
            running = true
            Thread({
                while (running && !ss.isClosed) {
                    try {
                        val client = ss.accept()
                        executor.submit { handleClient(client) }
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            }, "bit-local-html-bridge").apply {
                isDaemon = true
                start()
            }
        }

        fun stop() {
            running = false
            runCatching { serverSocket?.close() }
            executor.shutdownNow()
        }

        private fun handleClient(socket: Socket) {
            socket.use { s ->
                val reader = s.getInputStream().bufferedReader(StandardCharsets.UTF_8)
                val requestLine = reader.readLine() ?: return
                val rawPath = requestLine.split(' ').getOrNull(1)?.substringBefore('?') ?: "/"
                val decoded = URLDecoder.decode(rawPath.trimStart('/'), StandardCharsets.UTF_8.name())
                val canonRoot = rootDir.canonicalFile
                var target = File(canonRoot, decoded.ifBlank { "index.html" }).canonicalFile
                if (target.isDirectory) target = File(target, "index.html").canonicalFile
                val inside = target.path == canonRoot.path || target.path.startsWith(canonRoot.path + File.separator)

                val out = BufferedOutputStream(s.getOutputStream())
                if (!inside || !target.exists() || !target.isFile) {
                    val body = "404 Not Found".toByteArray(StandardCharsets.UTF_8)
                    val header = "HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray(StandardCharsets.US_ASCII))
                    out.write(body)
                    out.flush()
                    return
                }
                val mime = OpenTargetResolver.mimeTypeFor(target.name)
                val len = target.length()
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $mime; charset=utf-8\r\n")
                    append("Content-Length: $len\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(StandardCharsets.US_ASCII))
                FileInputStream(target).use { input ->
                    input.copyTo(out)
                }
                out.flush()
            }
        }
    }
}
