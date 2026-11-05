package com.silentzone

import com.silentzone.location.ProximityPolicy
import com.silentzone.location.ProximityPolicy.Position
import com.silentzone.location.ProximityPolicy.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeProximityEvaluationTest {
    @Test fun uncertaintyDoesNotCauseBoundaryFlapping() {
        val positions = listOf(95f, 103f, 109f, 99f).map { ProximityPolicy.classify(it, 100f, 10f) }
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

    @Test fun gpsOnlyRunsNearABoundary() {
        assertEquals(Tier.NEAR, ProximityPolicy.tierFor(300f, 20f, 0f))
        assertEquals(Tier.MID, ProximityPolicy.tierFor(2_000f, 20f, 0f))
        assertEquals(Tier.FAR, ProximityPolicy.tierFor(20_000f, 50f, 0f))
    }

    @Test fun fastTravelSwitchesToGpsEarly() {
        // 20 m/s (72 km/h) looks 2.4 km ahead.
        assertEquals(Tier.NEAR, ProximityPolicy.tierFor(2_000f, 20f, 20f))
    }

    @Test fun vagueFixCannotHideANearbyBoundary() {
        assertEquals(Tier.NEAR, ProximityPolicy.tierFor(1_000f, 600f, 0f))
    }

    @Test fun recoveryRejectsOldOrVagueFixes() {
        assertFalse(ProximityPolicy.usableForRecovery(true, 30f, 3 * 60_000L))
        assertFalse(ProximityPolicy.usableForRecovery(true, 500f, 1_000L))
        assertTrue(ProximityPolicy.usableForRecovery(true, 30f, 60_000L))
    }

    @Test fun boundaryDistanceWorksFromBothSides() {
        assertEquals(50f, ProximityPolicy.boundaryDistance(150f, 100f))
        assertEquals(40f, ProximityPolicy.boundaryDistance(60f, 100f))
    }
}
