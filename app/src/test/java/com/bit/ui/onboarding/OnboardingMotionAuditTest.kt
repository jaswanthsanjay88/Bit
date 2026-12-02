package com.bit.ui.onboarding

import com.bit.ui.motion.resolveBitMotionPolicy
import com.bit.ui.theme.OnboardingMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Verifies onboarding motion token math and reduced-motion policy guarantees:
 * - Functional spring overshoot <= 3%
 * - Maximum non-hero transition duration <= 480ms
 * - Reduced motion disables continuous loops & spatial mark travel
 */
class OnboardingMotionAuditTest {

    @Test
    fun functionalSprings_keepOvershootUnderThreePercent() {
        fun overshoot(zeta: Float): Double =
            exp((-PI * zeta.toDouble()) / sqrt(1.0 - zeta.toDouble() * zeta.toDouble()))

        val selectOvershoot = overshoot(OnboardingMotionTokens.SelectDampingRatio)
        val stageOvershoot = overshoot(OnboardingMotionTokens.StageDampingRatio)
        val heroOvershoot = overshoot(OnboardingMotionTokens.HeroSparkleBloomDampingRatio)

        assertTrue("Select spring overshoot $selectOvershoot must be <= 3%", selectOvershoot <= 0.03)
        assertTrue("Stage spring overshoot $stageOvershoot must be <= 3%", stageOvershoot <= 0.03)
        assertTrue("Hero sparkle overshoot $heroOvershoot must be <= 8.5%", heroOvershoot <= 0.085)
    }

    @Test
    fun nonHeroMotionDurations_stayWithinBudget() {
        assertEquals(120, OnboardingMotionTokens.PressDurationMs)
        assertEquals(0.97f, OnboardingMotionTokens.PressScale, 0.001f)
        assertTrue(OnboardingMotionTokens.SwapOutDurationMs <= 480)
        assertTrue(OnboardingMotionTokens.SwapInDurationMs + OnboardingMotionTokens.SwapInDelayMs <= 480)
        assertTrue(OnboardingMotionTokens.ErrorShakeDurationMs <= 480)
        assertTrue(OnboardingMotionTokens.PrivateRingDurationMs <= 480)
        assertTrue(OnboardingMotionTokens.SuccessSwellDurationMs <= 480)
        assertEquals(150, OnboardingMotionTokens.ReducedMotionFadeMs)
    }

    @Test
    fun reducedMotionPolicy_disablesContinuousLoopsAndSpatialTravel() {
        val policy = resolveBitMotionPolicy(appReduceMotion = false, systemAnimationsDisabled = true)
        assertTrue(policy.reduceMotion)
        assertFalse(policy.allowContinuousMotion)
        assertFalse(policy.allowSpatialTransitions)
    }
}
