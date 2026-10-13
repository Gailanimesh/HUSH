package com.silentzone

import com.silentzone.location.ProximityPolicy
import com.silentzone.location.ProximityPolicy.Position
import org.junit.Assert.*
import org.junit.Test

class RealtimeProximityEvaluationTest {
    @Test fun uncertaintyDoesNotCauseBoundaryFlapping() {
        val positions = listOf(95f, 103f, 109f, 99f).map {
            ProximityPolicy.classify(it, 100f, 10f)
        }
        assertTrue(positions.all { it == Position.UNCERTAIN })
        assertEquals(Position.INSIDE, ProximityPolicy.classify(80f, 100f, 10f))
        assertEquals(Position.OUTSIDE, ProximityPolicy.classify(120f, 100f, 10f))
    }
    @Test fun staleAndMissingAccuracyCannotTrigger() {
        assertFalse(ProximityPolicy.usableFix(true, 10f, 30001L))
        assertFalse(ProximityPolicy.usableFix(false, 0f, 0L))
        assertFalse(ProximityPolicy.usableFix(true, Float.NaN, 0L))
        assertTrue(ProximityPolicy.usableFix(true, 10f, 1000L))
    }
    @Test fun travelAlarmUsesMinimumRegisteredRadius() {
        assertEquals(Position.INSIDE, ProximityPolicy.classify(80f, 50f, 10f))
    }
}
