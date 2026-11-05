package com.silentzone.places

import com.silentzone.location.ProximityPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyLocationRuleTest {
    @Test
    fun acceptsFixAtBothLimits() {
        assertTrue(ProximityPolicy.usableForNearby(300f, 300_000L))
    }

    @Test
    fun rejectsPoorAccuracy() {
        assertFalse(ProximityPolicy.usableForNearby(301f, 0L))
    }

    @Test
    fun rejectsOldFix() {
        assertFalse(ProximityPolicy.usableForNearby(50f, 300_001L))
    }

    @Test
    fun rejectsMissingAccuracy() {
        assertFalse(ProximityPolicy.usableForNearby(null, 0L))
    }
}
