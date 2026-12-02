package com.bit.ui.onboarding

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies process-death restoration via [OnboardingSavedStateCodec] and offline/error state
 * transitions across both Full power and Private onboarding flows.
 */
class OnboardingSavedStateAndFlowTest {

    @Test
    fun savedStateCodec_roundTripsStepModeTogglesAndWifiDecision() {
        val handle = SavedStateHandle()
        val original = OnboardingUiState(
            step = OnboardingStep.Permissions,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            waitingForWifi = true,
            meteredDecisionMade = true,
            voiceToggleOn = false,
            notificationsToggleOn = true,
            backgroundToggleOn = false,
            selectedOfflineModelId = "qwen2.5-1.5b-q4km"
        )

        OnboardingSavedStateCodec.persist(handle, original)
        val restored = OnboardingSavedStateCodec.restore(handle)

        assertEquals(OnboardingStep.Permissions, restored.step)
        assertEquals(ThinkingMode.OfflineOnly, restored.thinkingMode)
        assertTrue(restored.modeLocked)
        assertTrue(restored.waitingForWifi)
        assertTrue(restored.meteredDecisionMade)
        assertFalse(restored.voiceToggleOn)
        assertTrue(restored.notificationsToggleOn)
        assertFalse(restored.backgroundToggleOn)
        assertEquals("qwen2.5-1.5b-q4km", restored.selectedOfflineModelId)
    }

    @Test
    fun offlineErrorInFullPower_showsPausedCapsuleButAllowsFinishingChat() {
        val state = OnboardingUiState(
            step = OnboardingStep.Done,
            thinkingMode = ThinkingMode.BYOK,
            modeLocked = true,
            essentialsError = "No internet connection",
            errorShakeKey = 1
        )
        assertTrue(state.hasAnyInstallError)
        assertTrue(state.isChatReadyToOpen)
    }

    @Test
    fun offlineErrorInPrivateMode_marksPausedRetryOnDoneCta() {
        val state = OnboardingUiState(
            step = OnboardingStep.Done,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            modelState = ModelSetupState.Failed("No internet connection"),
            errorShakeKey = 1
        )
        assertTrue(state.hasAnyInstallError)
        assertFalse(state.isChatReadyToOpen)
    }
}
