package com.bit.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies onboarding hard constraint #4 (never block the user waiting for downloads)
 * and RAM-matched recommended offline model selection across device tiers.
 */
class OnboardingEssentialsGatingTest {

    @Test
    fun bothModes_neverBlockContinueOrStartChattingWhileDownloadsRun() {
        val agentDownloading = OnboardingUiState(
            step = OnboardingStep.GetReady,
            thinkingMode = ThinkingMode.BYOK,
            modeLocked = true,
            sttProgress = 0.25f,
            ttsProgress = 0.0f,
            workspaceProgress = 0.4f,
            sdkProgress = 0.1f,
            gradleProgress = 0.1f,
            essentialsDone = false
        )
        assertTrue("BYOK & Agent must never block onboarding", agentDownloading.isChatReadyToOpen)

        val offlineDownloading = OnboardingUiState(
            step = OnboardingStep.GetReady,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            modelState = ModelSetupState.Downloading(progress = 0.42f)
        )
        assertTrue("Offline only must not block Continue while downloading", offlineDownloading.isChatReadyToOpen)
    }

    @Test
    fun recommendedOfflineModel_matchesDeviceRamAndDisplaysFitsYourPhone() {
        val compact = OnboardingUiState(totalRamGb = 4.0f).recommendedOfflineModel
        assertEquals("liquid-lfm2-350m", compact.id)
        assertEquals("Fits your phone", compact.desc)

        val mid = OnboardingUiState(totalRamGb = 8.0f).recommendedOfflineModel
        assertEquals("qwen3.5-0.8b-q4km", mid.id)
        assertEquals("Fits your phone", mid.desc)

        val high = OnboardingUiState(totalRamGb = 12.0f).recommendedOfflineModel
        assertEquals("qwen2.5-1.5b-q4km", high.id)
        assertEquals("Fits your phone", high.desc)
    }

    @Test
    fun combinedSetupProgress_computesBoundedProgressForAgentAndOffline() {
        val agent = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 0.5f,
            sdkProgress = 0.5f,
            gradleProgress = 0.5f
        )
        assertEquals(0.6667f, agent.combinedSetupProgress, 0.01f)

        val offline = OnboardingUiState(
            thinkingMode = ThinkingMode.OfflineOnly,
            modelState = ModelSetupState.Downloading(progress = 0.5f)
        )
        assertEquals(0.5f, offline.combinedSetupProgress, 0.01f)
    }
}
