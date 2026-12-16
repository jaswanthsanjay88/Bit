package com.bit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafAccessTest {

    @Test
    fun `permission denial detection matches DownloadStorageProvider and SecurityException`() {
        val sampleMsg =
            "I/O error reading URI content://com.android.providers.downloads.documents/document/msf%3A1000245948: " +
                "Permission Denial: opening provider com.android.providers.downloads.DownloadStorageProvider " +
                "from ProcessRecord{a5808d9 7362:com.bit.agent/u0a866} (pid=7362, uid=10866) requires that you obtain access using ACTION_OPEN_DOCUMENT or related APIs"

        assertTrue(SafAccess.isPermissionDenialMessage(sampleMsg))
        assertTrue(SafAccess.isPermissionDenialError(SecurityException("no grant")))
        assertFalse(SafAccess.isPermissionDenialMessage("Invalid GGUF header magic"))
        assertFalse(SafAccess.isPermissionDenialError(IllegalStateException("Out of memory")))
    }

    @Test
    fun `sanitizeFileName strips path traversal and unsafe characters`() {
        assertEquals("Cloak-VLE-Q4_K_M.gguf", SafAccess.sanitizeFileName("/storage/emulated/0/Download/Cloak-VLE-Q4_K_M.gguf"))
        assertEquals("my_model_v1_.gguf", SafAccess.sanitizeFileName("..my model:v1?.gguf"))
        assertEquals("imported_model.gguf", SafAccess.sanitizeFileName("   ///   "))
    }
}
