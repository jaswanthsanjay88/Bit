package com.bit.viewmodel

import android.graphics.Bitmap
import com.bit.models.ModelType
import com.bit.models.messages.ToolChainStepData

// ════════════════════════════════════════════
//  CHAT UI STATE GROUPS
//  Grouped by update frequency for optimal recomposition.
// ════════════════════════════════════════════

// ── HOT — updates per token (~50ms during generation) ──

data class StreamingState(
    val userMessage: String? = null,
    val assistantMessage: String = "",
    val image: Bitmap? = null,
    val imageProgress: Float = 0f,
    val imageStep: String = ""
)

// ── WARM — updates per user action / phase change ──

data class ChatUiState(
    val isGenerating: Boolean = false,
    val currentChatId: String? = null,
    val error: String? = null,
    val generationType: ModelType = ModelType.TEXT_GENERATION,
    val thinkingEnabled: Boolean = false,
    val modelSupportsThinking: Boolean = false
)

data class AgentState(
    val phase: AgentPhase = AgentPhase.Idle,
    val plan: String? = null,
    val summary: String? = null,
    val toolChainSteps: List<ToolChainStepData> = emptyList(),
    val currentRound: Int = 0,
    val events: List<com.bit.models.messages.StepEvent> = emptyList()
)

data class RagState(
    val context: String? = null,
    val results: List<RagQueryDisplayResult> = emptyList()
)

data class AgentActivityState(
    val isRunning: Boolean = false,
    val statusText: String = "",
    val elapsedSec: Long = 0L,
    val isHeartbeat: Boolean = false,
    val showSwitchModel: Boolean = false,
    val modelName: String = "",
    val provider: String = "",
    val tokensPerSecond: Float = 0f
)

// ── COLD — updates rarely / per session ──

data class ChatConfigState(
    val streamingEnabled: Boolean = true,
    val chatMemoryEnabled: Boolean = true,
    val showDynamicWindow: Boolean = false,
    val showModelList: Boolean = false
)
