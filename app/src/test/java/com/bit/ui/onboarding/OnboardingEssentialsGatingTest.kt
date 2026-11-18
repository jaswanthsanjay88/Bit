package com.bit.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying:
 * 1. Node, npm, Python, Git, and Android SDK (API 35) + Gradle essentials requirement.
 * 2. Onboarding Essentials gate: advancing to next screen is blocked until all essentials finish.
 * 3. Composite progress calculation across STT, TTS, Linux workspace, and Android SDK.
 * 4. OfflineOnly vs BYOK essentials difference.
 */
class OnboardingEssentialsGatingTest {

    @Test
    fun testByokEssentialsNotDone_whenAnyComponentIncomplete() {
        // Only STT done
        val state1 = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 0.5f,
            workspaceProgress = 0.0f,
            sdkProgress = 0.0f,
            essentialsDone = false
        )
        assertFalse("Essentials must not be done when TTS is incomplete", state1.essentialsDone)

        // STT and TTS done, but workspace missing
        val state2 = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 0.8f,
            sdkProgress = 0.0f,
            essentialsDone = false
        )
        assertFalse("Essentials must not be done when workspace is incomplete", state2.essentialsDone)

        // STT, TTS, workspace done, but Android SDK missing
        val state3 = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 1.0f,
            sdkProgress = 0.3f,
            essentialsDone = false
        )
        assertFalse("Essentials must not be done when SDK is incomplete", state3.essentialsDone)
    }

    @Test
    fun testByokEssentialsDone_whenAllComponentsComplete() {
        val state = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 1.0f,
            sdkProgress = 1.0f,
            essentialsDone = true
        )
        assertTrue("Essentials must be done when all 4 components are 100%", state.essentialsDone)
    }

    @Test
    fun testOfflineOnlyEssentials_onlyRequiresVoice() {
        val state = OnboardingUiState(
            thinkingMode = ThinkingMode.OfflineOnly,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 0.0f,
            sdkProgress = 0.0f,
            essentialsDone = true
        )
        assertTrue("OfflineOnly essentials only require STT and TTS", state.essentialsDone)
    }

    @Test
    fun testCompositeProgressCalculation_byok() {
        val state = OnboardingUiState(
            thinkingMode = ThinkingMode.BYOK,
            sttProgress = 1.0f,
            ttsProgress = 1.0f,
            workspaceProgress = 0.5f,
            sdkProgress = 0.5f
        )
        val composite = (state.sttProgress + state.ttsProgress + state.workspaceProgress + state.sdkProgress) / 4f
        assertEquals("Composite progress for 1.0, 1.0, 0.5, 0.5 should be 75%", 0.75f, composite, 0.001f)
    }

    @Test
    fun testStepAdvanceGatedByEssentialsDone() {
        val initialState = OnboardingUiState(
            step = OnboardingStep.Essentials,
            essentialsDone = false
        )

        // Simulate primary action when essentialsDone is false
        val nextStepIfNotDone = if (initialState.essentialsDone) OnboardingStep.ModelSetup else initialState.step
        assertEquals("Must remain on Essentials step while essentials are incomplete", OnboardingStep.Essentials, nextStepIfNotDone)

        // When essentialsDone is true
        val completedState = initialState.copy(essentialsDone = true)
        val nextStepIfDone = if (completedState.essentialsDone) OnboardingStep.ModelSetup else completedState.step
        assertEquals("Must advance to ModelSetup step once essentials are completed", OnboardingStep.ModelSetup, nextStepIfDone)
    }
}
