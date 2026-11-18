package com.bit.ui.onboarding

import androidx.compose.runtime.Immutable

enum class OnboardingStep {
    ThinkingMode, // Screen 1: Choose how Bit thinks (Offline Only vs BYOK & Agentic)
    Essentials,   // Screen 2: Setup essentials (STT, TTS, Workspace)
    ModelSetup,   // Screen 3: Model or provider setup
    Permissions,  // Screen 4: Permissions (avatar reacts)
    Done          // Screen 5: Done (avatar greets with chosen mode)
}

enum class ThinkingMode {
    OfflineOnly, // 100% on-device, 0 bytes leave phone, no providers, no Linux workspace
    BYOK         // Full Agentic Agent: Cloud providers (Kilo free & BYOK), offline models, Linux workspaces, tools, MCP
}

sealed interface ModelSetupState {
    data object NotStarted : ModelSetupState
    data class Downloading(
        val progress: Float,
        val speedText: String = "",
        val etaText: String = ""
    ) : ModelSetupState
    data object Ready : ModelSetupState
    data class Failed(val reason: String) : ModelSetupState
}

@Immutable
data class RecommendedModelItem(
    val id: String,
    val name: String,
    val size: String,
    val desc: String,
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val progress: Float = 0f
)

@Immutable
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.ThinkingMode,
    val thinkingMode: ThinkingMode = ThinkingMode.BYOK,
    val totalRamGb: Float = 8f,
    // Essentials progress (STT, TTS, Workspace, SDK & Gradle)
    val sttProgress: Float = 0f,
    val ttsProgress: Float = 0f,
    val workspaceProgress: Float = 0f,
    val sdkProgress: Float = 0f,
    val gradleProgress: Float = 0f,
    val essentialsDownloading: Boolean = false,
    val essentialsDone: Boolean = false,
    val essentialsStageMessage: String = "",
    // Model state
    val offlineModels: List<RecommendedModelItem> = emptyList(),
    val selectedOfflineModelId: String = "qwen3.5-0.8b-q4km",
    val modelState: ModelSetupState = ModelSetupState.NotStarted,
    // Cloud state
    val kiloActive: Boolean = true,
    // Permissions
    val micGranted: Boolean = false,
    val micPermanentlyDenied: Boolean = false,
    val notificationsGranted: Boolean = false,
    val notificationsPermanentlyDenied: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false
) {
    val grantedPermissionsCount: Int
        get() = (if (micGranted) 1 else 0) +
                (if (notificationsGranted) 1 else 0) +
                (if (batteryOptimizationIgnored) 1 else 0)
}

sealed interface OnboardingEvent {
    data class SelectThinkingMode(val mode: ThinkingMode) : OnboardingEvent
    data class SelectOfflineModel(val modelId: String) : OnboardingEvent
    data class StartOfflineModelDownload(val modelId: String) : OnboardingEvent
    data object PrimaryAction : OnboardingEvent
    data object SecondaryAction : OnboardingEvent
    data object BackPressed : OnboardingEvent
    data object RefreshPermissions : OnboardingEvent
    data class UpdateMicPermission(val granted: Boolean, val permanentlyDenied: Boolean = false) : OnboardingEvent
    data class UpdateNotificationsPermission(val granted: Boolean, val permanentlyDenied: Boolean = false) : OnboardingEvent
    data class UpdateBatteryOptimization(val ignored: Boolean) : OnboardingEvent
}
