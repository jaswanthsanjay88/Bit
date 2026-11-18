package com.bit.state

import com.bit.models.state.EmbeddingModelState
import com.bit.models.state.TtsPlaybackState
import com.bit.models.state.SttSessionState
import com.bit.models.state.CommandExecutionState
import com.bit.models.state.LocalEngineRuntimeState
import com.bit.models.state.ToolchainProvisioningState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsystemStateMachinesTest {

    // ────────────────────────────────────────────────────────────────────────
    // 1. Embedding State Machine Invariant Tests
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testEmbeddingStateInvariants() {
        // NotDownloaded
        val notDownloaded = EmbeddingModelState.NotDownloaded
        assertFalse(notDownloaded.isReady)
        assertFalse(notDownloaded.isDownloading)
        assertEquals("Not Initialized", notDownloaded.statusText)

        // Downloading
        val downloading = EmbeddingModelState.Downloading(
            progress = 0.45f,
            downloadedBytes = 45_000_000L,
            totalBytes = 100_000_000L,
            statusMessage = "Downloading: 45%"
        )
        assertFalse(downloading.isReady)
        assertTrue(downloading.isDownloading)
        assertEquals(0.45f, downloading.progress, 0.001f)
        assertEquals("Downloading: 45%", downloading.statusText)

        // Downloaded
        val downloaded = EmbeddingModelState.Downloaded
        assertFalse(downloaded.isReady)
        assertFalse(downloaded.isDownloading)
        assertEquals("Download complete", downloaded.statusText)

        // Initializing
        val initializing = EmbeddingModelState.Initializing
        assertFalse(initializing.isReady)
        assertFalse(initializing.isDownloading)
        assertEquals("Checking models...", initializing.statusText)

        // Ready
        val ready = EmbeddingModelState.Ready(dimension = 384)
        assertTrue(ready.isReady)
        assertFalse(ready.isDownloading)
        assertEquals(384, ready.dimension)
        assertEquals("Ready (dim: 384)", ready.statusText)

        // Error
        val error = EmbeddingModelState.Error("CRC mismatch")
        assertFalse(error.isReady)
        assertFalse(error.isDownloading)
        assertEquals("Error: CRC mismatch", error.statusText)
    }

    // ────────────────────────────────────────────────────────────────────────
    // 2. TTS State Machine Invariant Tests
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testTtsPlaybackStateInvariants() {
        val uninit = TtsPlaybackState.Uninitialized
        assertFalse(uninit.isPlaying)
        assertFalse(uninit.isSynthesizing)

        val idle = TtsPlaybackState.Idle
        assertFalse(idle.isPlaying)
        assertFalse(idle.isSynthesizing)

        val synth = TtsPlaybackState.Synthesizing(messageId = "msg-123", progress = 0.2f)
        assertTrue(synth.isPlaying)
        assertTrue(synth.isSynthesizing)
        assertEquals("msg-123", synth.messageId)
        assertEquals(0.2f, synth.progress, 0.001f)

        // Streaming playback while still synthesizing remaining chunks
        val playingStreaming = TtsPlaybackState.Playing(
            messageId = "msg-123",
            progress = 0.8f,
            isSynthesizingRemaining = true
        )
        assertTrue(playingStreaming.isPlaying)
        assertTrue(playingStreaming.isSynthesizing)

        // Pure playback after synthesis finished
        val playingFinished = TtsPlaybackState.Playing(
            messageId = "msg-123",
            progress = 1.0f,
            isSynthesizingRemaining = false
        )
        assertTrue(playingFinished.isPlaying)
        assertFalse(playingFinished.isSynthesizing)

        val err = TtsPlaybackState.Error("Out of memory")
        assertFalse(err.isPlaying)
        assertFalse(err.isSynthesizing)
        assertEquals("Out of memory", err.message)
    }

    // ────────────────────────────────────────────────────────────────────────
    // 3. STT Session State Tests
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testSttSessionStateTransitions() {
        val ready: SttSessionState = SttSessionState.Ready
        assertTrue(ready is SttSessionState.Ready)

        val recording: SttSessionState = SttSessionState.Recording(amplitude = 0.75f)
        assertEquals(0.75f, (recording as SttSessionState.Recording).amplitude, 0.001f)

        val transcribing: SttSessionState = SttSessionState.Transcribing
        assertTrue(transcribing is SttSessionState.Transcribing)

        val success: SttSessionState = SttSessionState.Success("Hello world")
        assertEquals("Hello world", (success as SttSessionState.Success).text)

        val error: SttSessionState = SttSessionState.Error("Mic timeout")
        assertEquals("Mic timeout", (error as SttSessionState.Error).message)
    }

    // ────────────────────────────────────────────────────────────────────────
    // 4. Command & Toolchain State Tests
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun testCommandExecutionStateTransitions() {
        val running = CommandExecutionState.Running("/install python")
        assertEquals("/install python", running.command)

        val success = CommandExecutionState.Success("/install python", "Installed Python 3.11")
        assertEquals("Installed Python 3.11", success.outputMessage)

        val failed = CommandExecutionState.Failed("/install python", "Network timeout")
        assertEquals("Network timeout", failed.errorMessage)
    }

    @Test
    fun testLocalEngineRuntimeState() {
        val loading = LocalEngineRuntimeState.LoadingModel(
            modelId = "qwen-2.5-coder",
            engineType = "GGUF",
            progress = 0.5f
        )
        assertEquals("qwen-2.5-coder", loading.modelId)
        assertEquals("GGUF", loading.engineType)
        assertEquals(0.5f, loading.progress, 0.001f)

        val active = LocalEngineRuntimeState.Active(
            modelId = "qwen-2.5-coder",
            engineType = "GGUF",
            isInferring = true
        )
        assertTrue(active.isInferring)

        val crashed = LocalEngineRuntimeState.Crashed(
            modelId = "qwen-2.5-coder",
            reason = "SIGSEGV in ggml_compute"
        )
        assertEquals("SIGSEGV in ggml_compute", crashed.reason)
    }
}
