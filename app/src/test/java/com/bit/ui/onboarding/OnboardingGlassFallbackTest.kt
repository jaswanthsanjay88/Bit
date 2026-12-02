package com.bit.ui.onboarding

import android.os.Build
import com.bit.ui.theme.GlassEffectMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Verifies Section 5.3 3-tier liquid glass fallback ladder across API levels & reduced modes:
 * - API 33+: FULL_REFRACTION
 * - API 31–32: BLUR_ONLY
 * - API < 31: OPAQUE_TINTED
 */
class OnboardingGlassFallbackTest {

    @Test
    fun resolveOnboardingGlassTier_matchesApiLadder() {
        assertEquals(
            OnboardingGlassTier.FULL_REFRACTION,
            resolveOnboardingGlassTier(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                glassMode = GlassEffectMode.ON
            )
        )
        assertEquals(
            OnboardingGlassTier.FULL_REFRACTION,
            resolveOnboardingGlassTier(
                sdkInt = 35,
                glassMode = GlassEffectMode.ON
            )
        )
        assertEquals(
            OnboardingGlassTier.BLUR_ONLY,
            resolveOnboardingGlassTier(
                sdkInt = Build.VERSION_CODES.S_V2, // API 32
                glassMode = GlassEffectMode.ON
            )
        )
        assertEquals(
            OnboardingGlassTier.BLUR_ONLY,
            resolveOnboardingGlassTier(
                sdkInt = Build.VERSION_CODES.S, // API 31
                glassMode = GlassEffectMode.ON
            )
        )
        assertEquals(
            OnboardingGlassTier.OPAQUE_TINTED,
            resolveOnboardingGlassTier(
                sdkInt = Build.VERSION_CODES.R, // API 30
                glassMode = GlassEffectMode.ON
            )
        )
        assertEquals(
            OnboardingGlassTier.OPAQUE_TINTED,
            resolveOnboardingGlassTier(
                sdkInt = Build.VERSION_CODES.Q, // API 29 (minSdk)
                glassMode = GlassEffectMode.ON
            )
        )
    }

    @Test
    fun resolveOnboardingGlassTier_respectsReducedMotionAndHighContrast() {
        assertEquals(
            OnboardingGlassTier.BLUR_ONLY,
            resolveOnboardingGlassTier(
                sdkInt = 35,
                glassMode = GlassEffectMode.ON,
                reduceMotion = true
            )
        )
        assertEquals(
            OnboardingGlassTier.OPAQUE_TINTED,
            resolveOnboardingGlassTier(
                sdkInt = 35,
                glassMode = GlassEffectMode.ON,
                highContrast = true
            )
        )
        assertEquals(
            OnboardingGlassTier.OPAQUE_TINTED,
            resolveOnboardingGlassTier(
                sdkInt = 35,
                glassMode = GlassEffectMode.OFF
            )
        )
    }
}
