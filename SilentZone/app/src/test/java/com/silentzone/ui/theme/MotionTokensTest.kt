package com.silentzone.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTokensTest {

    @Test
    fun animatorScaleZeroReducesMotion() {
        assertTrue(reduceMotionFrom(animatorDurationScale = 0f, animatorsEnabled = true))
    }

    @Test
    fun animatorsOffForTheProcessReducesMotion() {
        // Battery saver on some phones turns animators off without touching the setting.
        assertTrue(reduceMotionFrom(animatorDurationScale = 1f, animatorsEnabled = false))
    }

    @Test
    fun anyOtherScaleKeepsMotion() {
        assertFalse(reduceMotionFrom(animatorDurationScale = 1f, animatorsEnabled = true))
        assertFalse(reduceMotionFrom(animatorDurationScale = 0.5f, animatorsEnabled = true))
        assertFalse(reduceMotionFrom(animatorDurationScale = 10f, animatorsEnabled = true))
    }

    @Test
    fun tweenKeepsTheTempoAndDelay() {
        val spec = motionTween<Float>(
            reduceMotion = false,
            durationMillis = MotionDuration.Calm,
            easing = MotionEasing.EmphasizedDecelerate,
            delayMillis = 90
        )
        assertTrue(spec is TweenSpec<Float>)
        spec as TweenSpec<Float>
        assertEquals(MotionDuration.Calm, spec.durationMillis)
        assertEquals(90, spec.delay)
        assertSame(MotionEasing.EmphasizedDecelerate, spec.easing)
    }

    @Test
    fun tweenDefaultsToAMediumStateChange() {
        val spec = motionTween<Float>(reduceMotion = false) as TweenSpec<Float>
        assertEquals(MotionDuration.Medium, spec.durationMillis)
        assertEquals(0, spec.delay)
        assertSame(FastOutSlowInEasing, spec.easing)
    }

    @Test
    fun reducedTweenSnapsWithoutItsDelay() {
        val spec = motionTween<Float>(reduceMotion = true, durationMillis = MotionDuration.Hero, delayMillis = 200)
        assertTrue(spec is SnapSpec<Float>)
        assertEquals(0, (spec as SnapSpec<Float>).delay)
    }

    @Test
    fun springsSettleWithoutBounce() {
        val spec = motionSpring<Float>(reduceMotion = false) as SpringSpec<Float>
        assertEquals(1f, spec.dampingRatio)
        assertEquals(Spring.StiffnessMediumLow, spec.stiffness)
    }

    @Test
    fun onlyTheLandingSpringBounces() {
        val land = motionSpring<Float>(reduceMotion = false, kind = HushSpring.Land) as SpringSpec<Float>
        assertEquals(0.65f, land.dampingRatio)
        assertEquals(Spring.StiffnessMedium, land.stiffness)
        HushSpring.entries.filter { it != HushSpring.Land }.forEach {
            assertEquals("$it must not bounce", 1f, it.dampingRatio)
        }
    }

    @Test
    fun springCarriesItsVisibilityThreshold() {
        val spec = motionSpring(reduceMotion = false, visibilityThreshold = 0.002f) as SpringSpec<Float>
        assertEquals(0.002f, spec.visibilityThreshold)
    }

    @Test
    fun reducedSpringSnaps() {
        assertTrue(motionSpring<Float>(reduceMotion = true, kind = HushSpring.Land) is SnapSpec<Float>)
    }

    @Test
    fun durationsRiseFromQuickToHero() {
        val steps = listOf(MotionDuration.Quick, MotionDuration.Medium, MotionDuration.Calm, MotionDuration.Hero)
        assertEquals(listOf(150, 280, 450, 700), steps)
    }
}
