package com.bit.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OpenTargetResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolvesRelativeHtmlSpacesAndUnicodeInsideScopedWorkspace() {
        val wsRoot = tempFolder.newFolder("workspaces", "ws_alpha", "files")
        val subDir = File(wsRoot, "My App/café")
        subDir.mkdirs()
        val html = File(subDir, "hello world.html").apply {
            writeText("<html><body>Hello</body></html>")
        }

        val target = OpenTarget(
            chatId = "chat_1",
            runId = "run_1",
            workspaceId = "ws_alpha",
            relativePath = "./My App/café/hello world.html"
        )
        val res = OpenTargetResolver.resolve(target, wsRoot)
        assertTrue(res is OpenTargetResolution.Resolved)
        val resolved = res as OpenTargetResolution.Resolved
        assertEquals(html.canonicalFile, resolved.file)
        assertEquals(OpenTargetCategory.WEB_HTML, resolved.category)
        assertEquals("text/html", resolved.mimeType)
        val assetUrl = resolved.webAssetUrl
        assertNotNull(assetUrl)
        assertTrue(assetUrl!!.startsWith("https://${OpenTargetResolver.ASSET_HOST}/ws/ws_alpha/"))
        assertTrue(assetUrl.contains("hello%20world.html"))
    }

    @Test
    fun resolvesLineSuffixAndSandboxMountPath() {
        val wsRoot = tempFolder.newFolder("workspaces", "ws_beta", "files")
        val srcDir = File(wsRoot, "src").apply { mkdirs() }
        val ktFile = File(srcDir, "Main.kt").apply { writeText("fun main() {}\n") }

        val res = OpenTargetResolver.resolve(
            OpenTarget(workspaceId = "ws_beta", relativePath = "/workspace/src/Main.kt:42"),
            wsRoot
        )
        assertTrue(res is OpenTargetResolution.Resolved)
        val resolved = res as OpenTargetResolution.Resolved
        assertEquals(ktFile.canonicalFile, resolved.file)
        assertEquals(42, resolved.line)
        assertEquals(OpenTargetCategory.CODE, resolved.category)
    }

    @Test
    fun resolvesApkAndRejectsCrossWorkspaceOrTraversalPaths() {
        val base = tempFolder.newFolder("workspaces")
        val ws1 = File(base, "ws_1/files").apply { mkdirs() }
        val ws2 = File(base, "ws_2/files").apply { mkdirs() }

        val apk = File(ws1, "build/outputs/app-debug.apk").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        }
        val foreignFile = File(ws2, "secret.txt").apply { writeText("other chat") }

        val apkRes = OpenTargetResolver.resolve(
            OpenTarget(workspaceId = "ws_1", relativePath = "build/outputs/app-debug.apk"),
            ws1
        )
        assertTrue(apkRes is OpenTargetResolution.Resolved)
        assertEquals(OpenTargetCategory.APK, (apkRes as OpenTargetResolution.Resolved).category)
        assertEquals(apk.canonicalFile, apkRes.file)

        val foreignRes = OpenTargetResolver.resolve(
            OpenTarget(workspaceId = "ws_1", relativePath = foreignFile.absolutePath),
            ws1
        )
        assertTrue("Cross-workspace open must be rejected", foreignRes is OpenTargetResolution.InvalidScope)

        val traversalRes = OpenTargetResolver.resolve(
            OpenTarget(workspaceId = "ws_1", relativePath = "../../ws_2/files/secret.txt"),
            ws1
        )
        assertTrue("Traversal must be rejected", traversalRes is OpenTargetResolution.InvalidScope)
    }

    @Test
    fun missingFileReturnsSameWorkspaceSuggestions() {
        val wsRoot = tempFolder.newFolder("workspaces", "ws_find", "files")
        File(wsRoot, "nested/guide.md").apply {
            parentFile!!.mkdirs()
            writeText("# Guide")
        }

        val res = OpenTargetResolver.resolve(
            OpenTarget(workspaceId = "ws_find", relativePath = "guide.md"),
            wsRoot
        )
        assertTrue(res is OpenTargetResolution.Missing)
        val missing = res as OpenTargetResolution.Missing
        assertEquals(listOf("nested/guide.md"), missing.suggestions)
    }
}
