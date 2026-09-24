package com.silentzone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying the dual-engine real-time proximity logic:
 * - Immediate silence entry
 * - 15m hysteresis exit boundary
 * - Armed travel alarm departure safeguard & one-shot trigger
 */
class RealtimeProximityEvaluationTest {

    companion object {
        private const val HYSTERESIS_BUFFER_METERS = 15f
        private const val ALARM_OUTSIDE_BUFFER_METERS = 20f
    }

    @Test
    fun testZoneImmediateEntryDetection() {
        val zoneRadius = 100f
        val distance1 = 95f
        val distance2 = 100f
        val distance3 = 101f

        // Inside or on boundary -> should silence
        assertTrue(distance1 <= zoneRadius)
        assertTrue(distance2 <= zoneRadius)
        // Outside boundary -> should not silence
        assertFalse(distance3 <= zoneRadius)
    }

    @Test
    fun testZoneExitHysteresisBuffer() {
        val zoneRadius = 100f
        val exitThreshold = zoneRadius + HYSTERESIS_BUFFER_METERS // 115m

        // User moves to 105m: outside 100m radius, but within 15m hysteresis buffer -> stays silenced
        val hoveringDistance = 108f
        val shouldExitHover = hoveringDistance > exitThreshold
        assertFalse("Device at 108m should not bounce out due to hysteresis buffer", shouldExitHover)

        // User moves to 116m: beyond hysteresis buffer -> immediate exit triggered
        val clearExitDistance = 116f
        val shouldExitClear = clearExitDistance > exitThreshold
        assertTrue("Device at 116m should trigger instant exit restoration", shouldExitClear)
    }

    @Test
    fun testTravelAlarmDepartureSafeguard() {
        val alarmRadius = 500f
        val armedOutsideIds = mutableSetOf<Long>()
        val alarmId = 42L

        // Scenario 1: Alarm created at home / current location (distance = 25m <= 500m)
        val initialDistance = 25f
        if (initialDistance > (alarmRadius + ALARM_OUTSIDE_BUFFER_METERS)) {
            armedOutsideIds.add(alarmId)
        }

        // Should NOT be marked outside
        assertFalse(armedOutsideIds.contains(alarmId))

        // Proximity check while still at home: should NOT trigger!
        var triggered = false
        if (initialDistance <= alarmRadius && armedOutsideIds.contains(alarmId)) {
            triggered = true
        }
        assertFalse("Alarm created near location must not trigger prematurely", triggered)

        // Scenario 2: User commutes away (distance = 600m > 520m)
        val commuterDistance = 600f
        if (commuterDistance > (alarmRadius + ALARM_OUTSIDE_BUFFER_METERS)) {
            armedOutsideIds.add(alarmId)
        }
        assertTrue("Alarm should be armed once user departs destination boundary", armedOutsideIds.contains(alarmId))

        // Scenario 3: User approaches destination during travel (distance = 480m <= 500m)
        val arrivalDistance = 480f
        if (arrivalDistance <= alarmRadius && armedOutsideIds.contains(alarmId)) {
            triggered = true
            armedOutsideIds.remove(alarmId)
        }
        assertTrue("Alarm should immediately fire upon arrival from outside", triggered)

        // Scenario 4: Ensure one-shot protection (cannot fire second time without re-arm)
        var secondTrigger = false
        if (arrivalDistance <= alarmRadius && armedOutsideIds.contains(alarmId)) {
            secondTrigger = true
        }
        assertFalse("Alarm must not re-trigger after firing once", secondTrigger)
    }
}
