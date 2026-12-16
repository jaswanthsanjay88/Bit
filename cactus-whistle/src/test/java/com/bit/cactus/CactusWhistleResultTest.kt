package com.bit.cactus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CactusWhistleResultTest {
    @Test
    fun parsesSuccessfulTranscriptionJson() {
        val parsed = CactusWhistleNative.parseJsonResult(
            """{"text":"hello cactus","language":"en","ttft_ms":11.4,"decode_tps":48.2}"""
        )
        assertTrue(parsed.isSuccess)
        assertNull(parsed.error)
        assertEquals("hello cactus", parsed.text)
        assertEquals("en", parsed.language)
        assertEquals(11.4, parsed.ttftMs, 0.01)
    }

    @Test
    fun parsesStreamingDeltaJson() {
        val parsed = CactusWhistleNative.parseJsonResult(
            """{"text":"confirmed words","pending":"partial tail","language":"en"}"""
        )
        assertTrue(parsed.isSuccess)
        assertEquals("confirmed words", parsed.text)
        assertEquals("partial tail", parsed.pending)
    }

    @Test
    fun parsesErrorJson() {
        val parsed = CactusWhistleNative.parseJsonResult("""{"error":"Model load failed"}""")
        assertFalse(parsed.isSuccess)
        assertEquals("Model load failed", parsed.error)
    }
}
