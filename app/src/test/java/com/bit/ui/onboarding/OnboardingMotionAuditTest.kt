package com.bit.ui.onboarding

import com.bit.ui.motion.resolveBitMotionPolicy
import com.bit.ui.theme.OnboardingMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp

/**
 * Verifies Apple-grade onboarding spring contracts, splash/step timings, and reduced-motion rules.
 */
class OnboardingMotionAuditTest {

    @Test
    fun heroAndControlSprings_matchSpecDampingAndOvershootBudgets() {
        fun overshoot(zeta: Float): Double =
            exp((-PI * zeta.toDouble()) / kotlin.math.sqrt(1.0 - zeta.toDouble() * zeta.toDouble()))

        assertEquals(0.55f, OnboardingMotionTokens.HeroResizeResponseSec, 0.001f)
        assertEquals(0.88f, OnboardingMotionTokens.HeroResizeDampingRatio, 0.001f)
        assertEquals(0.45f, OnboardingMotionTokens.HeroAvatarResponseSec, 0.001f)
        assertEquals(0.80f, OnboardingMotionTokens.HeroAvatarDampingRatio, 0.001f)
        assertEquals(0.45f, OnboardingMotionTokens.SharedHeaderResponseSec, 0.001f)
        assertEquals(0.88f, OnboardingMotionTokens.SharedHeaderDampingRatio, 0.001f)
        assertEquals(0.35f, OnboardingMotionTokens.ShapeMorphResponseSec, 0.001f)
        assertEquals(0.85f, OnboardingMotionTokens.ShapeMorphDampingRatio, 0.001f)

        assertTrue(overshoot(OnboardingMotionTokens.HeroResizeDampingRatio) <= 0.01)
        assertTrue(overshoot(OnboardingMotionTokens.SelectDampingRatio) <= 0.03)
    }

    @Test
    fun stepAndSplashTimings_matchSpecification() {
        assertEquals(450, OnboardingMotionTokens.SplashRevealMs)
        assertEquals(220, OnboardingMotionTokens.SplashEyesOpenMs)
        assertEquals(400, OnboardingMotionTokens.SplashStarHalfTurnMs)
        assertEquals(90, OnboardingMotionTokens.SwapOutDurationMs)
        assertEquals(80, OnboardingMotionTokens.SwapInDelayMs)
        assertEquals(220, OnboardingMotionTokens.SwapInDurationMs)
        assertEquals(40, OnboardingMotionTokens.StaggerStepMs)
        assertEquals(3, OnboardingMotionTokens.StaggerMaxItems)
        assertEquals(120, OnboardingMotionTokens.GazeFollowMs)
        assertEquals(600, OnboardingMotionTokens.GazeReturnMs)
        assertEquals(300, OnboardingMotionTokens.ColorCrossfadeMs)
        assertEquals(160, OnboardingMotionTokens.SharedHeaderContentDelayMs)
        assertEquals(1.04f, OnboardingMotionTokens.GlassPressScale, 0.001f)
        assertEquals(100, OnboardingMotionTokens.ReducedMotionFadeMs)
    }

    @Test
    fun reducedMotionPolicy_disablesContinuousLoopsAndSpatialTravel() {
        val policy = resolveBitMotionPolicy(appReduceMotion = false, systemAnimationsDisabled = true)
        assertTrue(policy.reduceMotion)
        assertFalse(policy.allowContinuousMotion)
        assertFalse(policy.allowSpatialTransitions)
    }
}
