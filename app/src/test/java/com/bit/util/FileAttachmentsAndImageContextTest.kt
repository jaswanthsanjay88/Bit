package com.bit.util

import com.bit.agent.loop.ContextHygiene
import com.bit.api.ChatMessage
import com.bit.api.Participant
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater

class FileAttachmentsAndImageContextTest {

    @Test
    fun splitForDisplay_collapsesInlineAndWorkspaceAttachmentsIntoChips() {
        val inline = FileAttachments.FileAttachment(
            id = "1",
            name = "notes.txt",
            mime = "text/plain",
            sizeLabel = "120 B",
            inlineText = "line 1\nline 2",
            workspacePath = null
        )
        val workspaceDoc = FileAttachments.FileAttachment(
            id = "2",
            name = "report.pdf",
            mime = "application/pdf",
            sizeLabel = "2.1 MB, 14 pages",
            inlineText = null,
            workspacePath = ".bit/attachments/1203-abc-report.pdf"
        )
        val suffix = FileAttachments.buildMessageSuffix(listOf(inline, workspaceDoc))
        val imageNote = FileAttachments.imageWorkspaceNote("photo.png", ".bit/attachments/photo.png")
        val fullMessage = "Please inspect these\n\n$suffix\n\n$imageNote"

        val (visibleText, chips) = FileAttachments.splitForDisplay(fullMessage)

        assertEquals("Please inspect these", visibleText)
        assertEquals(3, chips.size)
        assertEquals("notes.txt", chips[0].name)
        assertNull(chips[0].workspacePath)
        assertEquals("report.pdf", chips[1].name)
        assertEquals(".bit/attachments/1203-abc-report.pdf", chips[1].workspacePath)
        assertEquals("photo.png", chips[2].name)
        assertEquals(".bit/attachments/photo.png", chips[2].workspacePath)
    }

    @Test
    fun pdfTextExtractor_extractsFlateCompressedTextStreams() {
        val contentStream = "BT /F1 12 Tf 72 720 Td (Hello BIT PDF) Tj T* [(World ) -200 (2026)] TJ ET"
            .toByteArray(StandardCharsets.ISO_8859_1)
        val deflater = Deflater()
        deflater.setInput(contentStream)
        deflater.finish()
        val deflated = ByteArrayOutputStream().use { out ->
            val buf = ByteArray(256)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }

        val fakePdf = ByteArrayOutputStream().apply {
            write("%PDF-1.4\n1 0 obj\n<< /Filter /FlateDecode /Length ${deflated.size} >>\nstream\n".toByteArray(StandardCharsets.US_ASCII))
            write(deflated)
            write("\nendstream\nendobj\n%%EOF".toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()

        val result = PdfTextExtractor.extract(fakePdf)
        assertNotNull(result)
        assertTrue(result!!.text.contains("Hello BIT PDF"))
        assertTrue(result.text.contains("World"))
        assertTrue(result.text.contains("2026"))
        assertEquals(1, result.pageCount)

        assertNull(PdfTextExtractor.extract("not a pdf".toByteArray()))
    }

    @Test
    fun contextHygiene_keepsLatestImagesAndStripsWithOcrWhenImagesDisabled() = runBlocking {
        val older1 = ChatMessage(id = "u1", text = "old 1", images = listOf("/tmp/a.jpg", "/tmp/b.jpg"), participant = Participant.USER)
        val older2 = ChatMessage(id = "u2", text = "old 2", images = listOf("/tmp/c.jpg"), participant = Participant.USER)
        val latestUser = ChatMessage(id = "u3", text = "current", images = listOf("/tmp/d.jpg", "/tmp/e.jpg"), participant = Participant.USER)
        val toolInspect = ChatMessage(id = "${ContextHygiene.TOOL_IMAGE_MSG_PREFIX}1", text = "crop", images = listOf("/tmp/crop.png"), participant = Participant.USER)

        val history = listOf(older1, older2, latestUser, toolInspect)
        val budgeted = ContextHygiene.prepareImageContext(
            history = history,
            includeImages = true,
            maxImages = 2,
            textFor = { p -> "OCR:${p.substringAfterLast('/')}" }
        )

        // latestUser & toolInspect stay full; older2 keeps /tmp/c.jpg (1/2) & older1 keeps 1/2 + OCR note for /tmp/a.jpg
        assertEquals(listOf("/tmp/d.jpg", "/tmp/e.jpg"), budgeted[2].images)
        assertEquals(listOf("/tmp/crop.png"), budgeted[3].images)
        assertEquals(listOf("/tmp/c.jpg"), budgeted[1].images)
        assertEquals(listOf("/tmp/b.jpg"), budgeted[0].images)
        assertTrue(budgeted[0].text.contains("OCR:a.jpg"))

        val textOnly = ContextHygiene.prepareImageContext(
            history = listOf(latestUser),
            includeImages = false,
            textFor = { p -> "Detected text from ${p.substringAfterLast('/')}" }
        )
        assertTrue(textOnly.single().images.isEmpty())
        assertTrue(textOnly.single().text.contains("Detected text from d.jpg"))
        assertTrue(textOnly.single().text.contains("Detected text from e.jpg"))
    }

    @Test
    fun messageContent_resolvesImageStoreNamesAndIgnoresLegacyBase64() {
        val multi = MessageContent(
            contentType = ContentType.TextWithImage,
            content = "look",
            imageData = "image-store:one.jpg|two.png"
        )
        assertEquals(listOf("one.jpg", "two.png"), multi.resolvedImageStoreNames())

        val legacy = MessageContent(
            contentType = ContentType.TextWithImage,
            content = "legacy",
            imageData = "/9j/4AAQSkZJRgABAQAAAQABAAD"
        )
        assertTrue(legacy.resolvedImageStoreNames().isEmpty())
        assertFalse(FileAttachments.isTextLike("doc.docx", DocumentParser.MimeTypes.DOCX))
        assertTrue(FileAttachments.isOfficeDocument("doc.docx", DocumentParser.MimeTypes.DOCX))
        assertTrue(FileAttachments.isPdf("paper.PDF", null))
    }
}
