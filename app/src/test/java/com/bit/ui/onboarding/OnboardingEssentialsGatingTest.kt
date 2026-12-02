package com.bit.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying the 4-screen redesign gating & background progress contract:
 * 1. Full power (`BYOK`) never gates Done (0 blocking waits; free cloud auto-selects).
 * 2. Private (`OfflineOnly`) gates Done ONLY on the local offline model readiness.
 * 3. Combined progress across Voice / Workspace / Dev tools / Offline model stays bounded 0..1.
 */
class OnboardingEssentialsGatingTest {

    @Test
    fun fullPowerMode_neverGatesDone_evenWhileInstallsAreIncomplete() {
        val state = OnboardingUiState(
            step = OnboardingStep.Done,
            thinkingMode = ThinkingMode.BYOK,
            modeLocked = true,
            sttProgress = 0.25f,
            ttsProgress = 0.0f,
            workspaceProgress = 0.4f,
            sdkProgress = 0.1f,
            gradleProgress = 0.1f,
            essentialsDone = false
        )

        assertTrue("Full power must allow Start chatting immediately", state.isChatReadyToOpen)
        assertNull("Full power must not show a Done gate progress fill", state.privateModelGateProgress)
    }

    @Test
    fun privateMode_gatesDoneOnlyOnOfflineModel_notVoice() {
        val downloading = OnboardingUiState(
            step = OnboardingStep.Done,
            thinkingMode = ThinkingMode.OfflineOnly,
            modeLocked = true,
            sttProgress = 0.0f,
            ttsProgress = 0.0f,
            modelState = ModelSetupState.Downloading(progress = 0.62f)
        )
        assertFalse("Private mode must wait while offline model downloads", downloading.isChatReadyToOpen)
        assertEquals(0.62f, downloading.privateModelGateProgress ?: -1f, 0.001f)

        val modelReadyVoicePending = downloading.copy(
            sttProgress = 0.2f,
            ttsProgress = 0.1f,
            modelState = ModelSetupState.Ready
        )
        assertTrue("Private mode unlocks once local model is ready even if Voice is still finishing", modelReadyVoicePending.isChatReadyToOpen)
        assertNull(modelReadyVoicePending.privateModelGateProgress)
    }

    @Test
    fun combinedSetupProgress_computesSinglePercentageAcrossModeTasks() {
        val fullPower = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 0.5f,
            sdkProgress = 0.5f,
            gradleProgress = 0.5f
        )
        // Voice = 1.0, Workspace = 0.5, Dev = 0.5 => average = 2.0 / 3.0 = 0.6667
        assertEquals(0.6667f, fullPower.combinedSetupProgress, 0.01f)

        val privateMode = OnboardingUiState(
            thinkingMode = ThinkingMode.OfflineOnly,
            sttProgress = 1.0f,
            ttsProgress = 0.0f,
            modelState = ModelSetupState.Downloading(progress = 0.5f)
        )
        // Voice = 0.5, Offline model = 0.5 => average = 0.5
        assertEquals(0.5f, privateMode.combinedSetupProgress, 0.01f)
    }
}
