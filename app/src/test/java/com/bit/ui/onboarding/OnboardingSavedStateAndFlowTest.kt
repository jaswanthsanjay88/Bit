package com.bit.ui.onboarding

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies process-death restoration via [OnboardingSavedStateCodec] and offline/error state
 * transitions across the 5-step onboarding flow.
 */
class OnboardingSavedStateAndFlowTest {

    @Test
    fun savedStateCodec_roundTripsStepModeWifiAndSelectedModel() {
        val handle = SavedStateHandle()
        val original = OnboardingUiState(
            step = OnboardingStep.GetReady,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            wifiOnlyDownloads = true,
            waitingForWifi = true,
            selectedOfflineModelId = "qwen2.5-1.5b-q4km"
        )

        OnboardingSavedStateCodec.persist(handle, original)
        val restored = OnboardingSavedStateCodec.restore(handle)

        assertEquals(OnboardingStep.GetReady, restored.step)
        assertEquals(ThinkingMode.OfflineOnly, restored.thinkingMode)
        assertTrue(restored.modeLocked)
        assertTrue(restored.wifiOnlyDownloads)
        assertTrue(restored.waitingForWifi)
        assertEquals("qwen2.5-1.5b-q4km", restored.selectedOfflineModelId)
    }

    @Test
    fun offlineErrorInBothModes_keepsPrimaryContinueUnblocked() {
        val agentState = OnboardingUiState(
            step = OnboardingStep.GetReady,
            thinkingMode = ThinkingMode.BYOK,
            modeLocked = true,
            essentialsError = OnboardingViewModel.OFFLINE_ERROR_COPY,
            errorShakeKey = 1
        )
        assertTrue(agentState.hasAnyInstallError)
        assertTrue(agentState.isChatReadyToOpen)

        val offlineState = OnboardingUiState(
            step = OnboardingStep.GetReady,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            modelState = ModelSetupState.Failed(OnboardingViewModel.OFFLINE_ERROR_COPY),
            errorShakeKey = 1
        )
        assertTrue(offlineState.hasAnyInstallError)
        assertTrue(offlineState.isChatReadyToOpen)
        assertFalse(offlineState.recommendedOfflineModel.id.isBlank())
    }
}
