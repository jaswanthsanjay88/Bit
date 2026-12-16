package com.bit.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CactusSttEngineTest {
    @Test
    fun normalizeLanguageMapsSupportedAndFallsBackToAuto() {
        assertEquals("auto", CactusSttEngine.normalizeLanguage(null))
        assertEquals("auto", CactusSttEngine.normalizeLanguage(""))
        assertEquals("auto", CactusSttEngine.normalizeLanguage("ja"))
        assertEquals("en", CactusSttEngine.normalizeLanguage("EN"))
        assertEquals("de", CactusSttEngine.normalizeLanguage("de"))
        assertEquals("fr", CactusSttEngine.normalizeLanguage("FR"))
        assertEquals("es", CactusSttEngine.normalizeLanguage("es"))
        assertEquals("it", CactusSttEngine.normalizeLanguage("it"))
        assertEquals("nl", CactusSttEngine.normalizeLanguage("nl"))
        assertEquals("pl", CactusSttEngine.normalizeLanguage("pl"))
    }

    @Test
    fun cleanTranscribedTextStripsTokensAndNoiseTags() {
        assertEquals(
            "hello world",
            CactusSttEngine.cleanTranscribedText("<|startoftranscript|><|en|> hello [music] world <|endoftext|>")
        )
        assertEquals("", CactusSttEngine.cleanTranscribedText("Thank you."))
        assertEquals("", CactusSttEngine.cleanTranscribedText("[silence]"))
    }

    @Test
    fun pcmToFloatConvertsLittleEndian16BitSamples() {
        // 2 samples: 0 (0x00, 0x00), 16384 (0x00, 0x40) -> ~0.5f
        val pcm = byteArrayOf(0x00, 0x00, 0x00, 0x40)
        val floats = CactusSttEngine.pcmToFloat(pcm)
        assertEquals(2, floats.size)
        assertEquals(0f, floats[0], 0.0001f)
        assertTrue(floats[1] in 0.499f..0.501f)
    }
}
