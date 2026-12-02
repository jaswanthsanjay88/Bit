package com.bit.ui.onboarding

import androidx.compose.runtime.Immutable

enum class OnboardingStep {
    Welcome,     // Screen 0: Meet BIT (continuous with splash)
    Mode,        // Screen 1: Full power (Recommended) vs Private
    Permissions, // Screen 2: Voice, Notifications, Run in background
    Done         // Screen 3: You're ready (gated only on Private local model)
}

enum class ThinkingMode {
    OfflineOnly, // Private: 100% on-device, nothing leaves phone
    BYOK         // Full power: Cloud models plus on-device tools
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
    val step: OnboardingStep = OnboardingStep.Welcome,
    val lastDirection: Int = 1,
    val thinkingMode: ThinkingMode = ThinkingMode.BYOK,
    val modeLocked: Boolean = false,
    val totalRamGb: Float = 8f,
    // Background essentials progress (Voice STT/TTS, Workspace, Dev tools/SDK)
    val sttProgress: Float = 0f,
    val ttsProgress: Float = 0f,
    val workspaceProgress: Float = 0f,
    val sdkProgress: Float = 0f,
    val gradleProgress: Float = 0f,
    val essentialsDownloading: Boolean = false,
    val essentialsDone: Boolean = false,
    val essentialsStageMessage: String = "",
    val essentialsError: String? = null,
    // Local offline model state (used by Private mode)
    val offlineModels: List<RecommendedModelItem> = emptyList(),
    val selectedOfflineModelId: String = "qwen3.5-0.8b-q4km",
    val modelState: ModelSetupState = ModelSetupState.NotStarted,
    // Background status capsule & metered network state
    val statusCapsuleExpanded: Boolean = false,
    val showTechnicalDetails: Boolean = false,
    val isMeteredNetwork: Boolean = false,
    val meteredOfferVisible: Boolean = false,
    val meteredDecisionMade: Boolean = false,
    val waitingForWifi: Boolean = false,
    // Permissions & sequential request toggles (default ON)
    val micGranted: Boolean = false,
    val micPermanentlyDenied: Boolean = false,
    val notificationsGranted: Boolean = false,
    val notificationsPermanentlyDenied: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val voiceToggleOn: Boolean = true,
    val notificationsToggleOn: Boolean = true,
    val backgroundToggleOn: Boolean = true,
    // Reactive mark triggers
    val grantedBurstKey: Int = 0,
    val errorShakeKey: Int = 0,
    val successMomentKey: Int = 0
) {
    /** Combined background setup fraction across all active tasks for the current mode. */
    val combinedSetupProgress: Float
        get() {
            val voice = ((sttProgress.coerceIn(0f, 1f) + ttsProgress.coerceIn(0f, 1f)) * 0.5f)
            return if (thinkingMode == ThinkingMode.BYOK) {
                val dev = ((sdkProgress.coerceIn(0f, 1f) + gradleProgress.coerceIn(0f, 1f)) * 0.5f)
                ((voice + workspaceProgress.coerceIn(0f, 1f) + dev) / 3f).coerceIn(0f, 1f)
            } else {
                val model = when (val m = modelState) {
                    is ModelSetupState.Ready -> 1f
                    is ModelSetupState.Downloading -> m.progress.coerceIn(0f, 1f)
                    else -> 0f
                }
                ((voice + model) * 0.5f).coerceIn(0f, 1f)
            }
        }

    /**
     * What chat truly needs before Done unlocks:
     * - Full power (`BYOK` -> AppMode.BOTH): free cloud models auto-select; zero blocking waits.
     * - Private (`OfflineOnly` -> AppMode.OFFLINE): local offline GGUF model must be ready.
     */
    val isChatReadyToOpen: Boolean
        get() = when (thinkingMode) {
            ThinkingMode.BYOK -> true
            ThinkingMode.OfflineOnly -> modelState is ModelSetupState.Ready
        }

    val privateModelGateProgress: Float?
        get() = when {
            thinkingMode != ThinkingMode.OfflineOnly -> null
            modelState is ModelSetupState.Ready -> null
            modelState is ModelSetupState.Downloading -> modelState.progress.coerceIn(0f, 1f)
            else -> 0f
        }

    val hasAnyInstallError: Boolean
        get() = essentialsError != null || (thinkingMode == ThinkingMode.OfflineOnly && modelState is ModelSetupState.Failed)
}

sealed interface OnboardingEvent {
    data class SelectThinkingMode(val mode: ThinkingMode) : OnboardingEvent
    data class SelectOfflineModel(val modelId: String) : OnboardingEvent
    data class StartOfflineModelDownload(val modelId: String) : OnboardingEvent
    data object PrimaryAction : OnboardingEvent
    data object SecondaryAction : OnboardingEvent
    data object BackPressed : OnboardingEvent
    data object RefreshPermissions : OnboardingEvent
    data object ToggleStatusExpanded : OnboardingEvent
    data object ToggleTechnicalDetails : OnboardingEvent
    data object RetryBackgroundSetup : OnboardingEvent
    data object WaitForWifi : OnboardingEvent
    data object DownloadNowOnMetered : OnboardingEvent
    data class SetVoiceToggle(val enabled: Boolean) : OnboardingEvent
    data class SetNotificationsToggle(val enabled: Boolean) : OnboardingEvent
    data class SetBackgroundToggle(val enabled: Boolean) : OnboardingEvent
    data class UpdateMicPermission(val granted: Boolean, val permanentlyDenied: Boolean = false) : OnboardingEvent
    data class UpdateNotificationsPermission(val granted: Boolean, val permanentlyDenied: Boolean = false) : OnboardingEvent
    data class UpdateBatteryOptimization(val ignored: Boolean) : OnboardingEvent
}
