package com.bit.ui.onboarding

import androidx.compose.runtime.Immutable
import com.bit.ui.bitbot.AvatarPalette

enum class OnboardingStep(val displayStepNumber: Int) {
    Splash(1),     // Step 0: Radial reveal splash (~1.2s -> Hello)
    Hello(1),      // Step 1: "Your AI, on your phone."
    Mode(2),       // Step 2: "How do you want to use BIT?"
    Customize(3),  // Step 3: "Pick your companion." (skippable)
    GetReady(4),   // Step 4: "Setting up your workspace." / "Get your first model." (non-blocking)
    Done(5);       // Step 5: "You're set."

    companion object {
        const val TOTAL_DISPLAY_STEPS = 5
    }
}

enum class ThinkingMode {
    BYOK,        // BYOK and Agent
    OfflineOnly  // Offline only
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
    val step: OnboardingStep = OnboardingStep.Splash,
    val lastDirection: Int = 1,
    val thinkingMode: ThinkingMode = ThinkingMode.BYOK,
    val modeLocked: Boolean = false,
    val totalRamGb: Float = 8f,
    // Avatar choices (synced live with Agent settings)
    val avatarShapeId: String = "round",
    val avatarColorId: String = AvatarPalette.DEFAULT_COLOR_ID,
    val customColorArgb: Long = AvatarPalette.DEFAULT_CUSTOM_ARGB,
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
    // Local offline model state (used by Offline only mode)
    val offlineModels: List<RecommendedModelItem> = emptyList(),
    val selectedOfflineModelId: String = "qwen3.5-0.8b-q4km",
    val modelState: ModelSetupState = ModelSetupState.NotStarted,
    // Consent, connectivity & Details sheet
    val wifiOnlyDownloads: Boolean = true,
    val isNetworkConnected: Boolean = true,
    val isMeteredNetwork: Boolean = false,
    val waitingForWifi: Boolean = false,
    val showDetailsSheet: Boolean = false,
    val isReplay: Boolean = false,
    val activeDownloadTickets: List<String> = emptyList(),
    // Reactive hero cues
    val nodKey: Int = 0,
    val errorShakeKey: Int = 0,
    val successMomentKey: Int = 0
) {
    /** Recommended single model for Step 4 (Offline only), fitted to phone RAM. */
    val recommendedOfflineModel: RecommendedModelItem
        get() {
            val preferredId = when {
                totalRamGb < 5.0f -> "liquid-lfm2-350m"
                totalRamGb >= 9.0f -> "qwen2.5-1.5b-q4km"
                else -> "qwen3.5-0.8b-q4km"
            }
            return offlineModels.firstOrNull { it.id == selectedOfflineModelId }
                ?: offlineModels.firstOrNull { it.id == preferredId }
                ?: offlineModels.firstOrNull()
                ?: RecommendedModelItem(
                    id = preferredId,
                    name = when (preferredId) {
                        "liquid-lfm2-350m" -> "Liquid LFM2 350M"
                        "qwen2.5-1.5b-q4km" -> "Qwen 2.5 1.5B"
                        else -> "Qwen 3.5 0.8B"
                    },
                    size = when (preferredId) {
                        "liquid-lfm2-350m" -> "280 MB"
                        "qwen2.5-1.5b-q4km" -> "1.1 GB"
                        else -> "600 MB"
                    },
                    desc = "Fits your phone"
                )
        }

    /** Combined background setup fraction across all active tasks for the current mode. */
    val combinedSetupProgress: Float
        get() = if (thinkingMode == ThinkingMode.BYOK) {
            val voice = ((sttProgress.coerceIn(0f, 1f) + ttsProgress.coerceIn(0f, 1f)) * 0.5f)
            val dev = ((sdkProgress.coerceIn(0f, 1f) + gradleProgress.coerceIn(0f, 1f)) * 0.5f)
            ((voice + workspaceProgress.coerceIn(0f, 1f) + dev) / 3f).coerceIn(0f, 1f)
        } else {
            when (val m = modelState) {
                is ModelSetupState.Ready -> 1f
                is ModelSetupState.Downloading -> m.progress.coerceIn(0f, 1f)
                else -> 0f
            }
        }

    val estimatedDownloadSizeLabel: String
        get() = if (thinkingMode == ThinkingMode.BYOK) {
            "~65 MB"
        } else {
            recommendedOfflineModel.size
        }

    /** Hard constraint: onboarding never blocks the user waiting for downloads. */
    val isChatReadyToOpen: Boolean = true

    val hasAnyInstallError: Boolean
        get() = essentialsError != null || (thinkingMode == ThinkingMode.OfflineOnly && modelState is ModelSetupState.Failed)
}

sealed interface OnboardingEvent {
    data object SplashFinished : OnboardingEvent
    data class SelectThinkingMode(val mode: ThinkingMode) : OnboardingEvent
    data class SelectAvatarShape(val shapeId: String) : OnboardingEvent
    data class SelectAvatarColor(val colorId: String) : OnboardingEvent
    data object ResetCustomizeAndSkip : OnboardingEvent
    data class SelectOfflineModel(val modelId: String) : OnboardingEvent
    data class StartOfflineModelDownload(val modelId: String) : OnboardingEvent
    data class SetWifiOnlyDownloads(val enabled: Boolean) : OnboardingEvent
    data object OpenDetailsSheet : OnboardingEvent
    data object DismissDetailsSheet : OnboardingEvent
    data object PrimaryAction : OnboardingEvent
    data object BackPressed : OnboardingEvent
    data object RetryBackgroundSetup : OnboardingEvent
}
