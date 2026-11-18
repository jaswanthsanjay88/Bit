package com.bit.models.state

/**
 * Explicit State Machines for BIT Subsystems.
 *
 * Replaces ad-hoc boolean flags, fragmented StateFlows, and string-based statuses
 * with strongly-typed sealed hierarchies. Each state machine makes illegal states
 * unrepresentable and enforces unidirectional state transitions.
 */

// ============================================================================
// 1. Embedding & Vector Search Subsystem State Machine
// ============================================================================

sealed interface EmbeddingModelState {
    /** Model is not present on disk or needs download */
    data object NotDownloaded : EmbeddingModelState {
        override val statusText: String = "Not Initialized"
        override val isReady: Boolean = false
        override val isDownloading: Boolean = false
    }

    /** Model is actively downloading over network */
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val statusMessage: String = "Starting download..."
    ) : EmbeddingModelState {
        override val statusText: String = statusMessage
        override val isReady: Boolean = false
        override val isDownloading: Boolean = true
    }

    /** Model binary is fully downloaded on disk and verified */
    data object Downloaded : EmbeddingModelState {
        override val statusText: String = "Download complete"
        override val isReady: Boolean = false
        override val isDownloading: Boolean = false
    }

    /** Model binary is being loaded into native memory */
    data object Initializing : EmbeddingModelState {
        override val statusText: String = "Checking models..."
        override val isReady: Boolean = false
        override val isDownloading: Boolean = false
    }

    /** Model is loaded in memory and ready for vector embeddings */
    data class Ready(val dimension: Int) : EmbeddingModelState {
        override val statusText: String = "Ready (dim: $dimension)"
        override val isReady: Boolean = true
        override val isDownloading: Boolean = false
    }

    /** Model encountered an error during download or initialization */
    data class Error(val message: String) : EmbeddingModelState {
        override val statusText: String = "Error: $message"
        override val isReady: Boolean = false
        override val isDownloading: Boolean = false
    }

    val statusText: String
    val isReady: Boolean
    val isDownloading: Boolean
}

// ============================================================================
// 2. Text-to-Speech (TTS) Subsystem State Machine
// ============================================================================

sealed interface TtsPlaybackState {
    /** Native TTS engine or model is not loaded */
    data object Uninitialized : TtsPlaybackState {
        override val isPlaying: Boolean = false
        override val isSynthesizing: Boolean = false
    }

    /** Engine is ready, idle, waiting for input */
    data object Idle : TtsPlaybackState {
        override val isPlaying: Boolean = false
        override val isSynthesizing: Boolean = false
    }

    /** Synthesizing audio tokens from text */
    data class Synthesizing(
        val messageId: String?,
        val progress: Float = 0f
    ) : TtsPlaybackState {
        override val isPlaying: Boolean = true
        override val isSynthesizing: Boolean = true
    }

    /** Actively playing audio chunks through speaker/headphones */
    data class Playing(
        val messageId: String?,
        val progress: Float = 0f,
        val isSynthesizingRemaining: Boolean = false
    ) : TtsPlaybackState {
        override val isPlaying: Boolean = true
        override val isSynthesizing: Boolean = isSynthesizingRemaining
    }

    /** Playback or synthesis failed */
    data class Error(val message: String) : TtsPlaybackState {
        override val isPlaying: Boolean = false
        override val isSynthesizing: Boolean = false
    }

    val isPlaying: Boolean
    val isSynthesizing: Boolean
}

// ============================================================================
// 3. Speech-to-Text (STT) Subsystem State Machine
// ============================================================================

sealed interface SttSessionState {
    /** Model files missing or uninitialized */
    data object NotReady : SttSessionState

    /** Idle and ready to listen */
    data object Ready : SttSessionState

    /** Actively capturing mic audio */
    data class Recording(val amplitude: Float = 0f) : SttSessionState

    /** Transcribing captured PCM audio via Whisper/Sherpa */
    data object Transcribing : SttSessionState

    /** Successfully transcribed speech */
    data class Success(val text: String) : SttSessionState

    /** Recording or transcription error */
    data class Error(val message: String) : SttSessionState
}

// ============================================================================
// 4. Workspace & Toolchain Provisioning State Machine
// ============================================================================

sealed interface ToolchainProvisioningState {
    data object Idle : ToolchainProvisioningState

    data class Scanning(val workspaceId: String) : ToolchainProvisioningState

    data class InstallingDistro(
        val distroName: String,
        val step: String?
    ) : ToolchainProvisioningState

    data class Ready(
        val distro: String?,
        val python: String?,
        val git: String?,
        val node: String?,
        val npm: String?,
        val androidSdk: String?,
        val gradle: String?
    ) : ToolchainProvisioningState

    data class Error(val message: String) : ToolchainProvisioningState
}

// ============================================================================
// 5. Command & Skill Execution State Machine
// ============================================================================

sealed interface CommandExecutionState {
    data object Idle : CommandExecutionState

    data class Running(val command: String) : CommandExecutionState

    data class Success(
        val command: String,
        val outputMessage: String
    ) : CommandExecutionState

    data class Failed(
        val command: String,
        val errorMessage: String
    ) : CommandExecutionState
}

// ============================================================================
// 6. Local Inference Worker Engine State Machine
// ============================================================================

sealed interface LocalEngineRuntimeState {
    data object Disconnected : LocalEngineRuntimeState

    data object Connecting : LocalEngineRuntimeState

    data object Idle : LocalEngineRuntimeState

    data class LoadingModel(
        val modelId: String,
        val engineType: String, // GGUF, VLM, DIFFUSION
        val progress: Float = 0f
    ) : LocalEngineRuntimeState

    data class Active(
        val modelId: String,
        val engineType: String,
        val isInferring: Boolean = false
    ) : LocalEngineRuntimeState

    data class Crashed(
        val modelId: String?,
        val reason: String
    ) : LocalEngineRuntimeState
}
