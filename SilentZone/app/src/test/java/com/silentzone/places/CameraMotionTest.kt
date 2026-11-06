package com.silentzone.places

import com.silentzone.ui.map.motionTransition
import com.silentzone.ui.theme.MotionDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMotionTest {

    @Test
    fun paintTransitionsFollowTheTempo() {
        val transition = motionTransition(reduceMotion = false, durationMs = MotionDuration.Medium)
        assertEquals(MotionDuration.Medium.toLong(), transition.duration)
        assertEquals(0L, transition.delay)
        assertTrue(transition.isEnablePlacementTransitions)
    }

    @Test
    fun reduceMotionTurnsPaintTransitionsOff() {
        val transition = motionTransition(reduceMotion = true, durationMs = MotionDuration.Medium)
        assertEquals(0L, transition.duration)
        assertEquals(0L, transition.delay)
        assertFalse(transition.isEnablePlacementTransitions)
    }
}
