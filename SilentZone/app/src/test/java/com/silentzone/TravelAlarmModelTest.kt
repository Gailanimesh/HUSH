package com.silentzone

import com.silentzone.data.model.TravelAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelAlarmModelTest {

    @Test
    fun testGeofenceRequestId() {
        val alarm = TravelAlarm(
            id = 99L,
            name = "Penn Station",
            latitude = 40.7505,
            longitude = -73.9934,
            radius = 500f,
            isArmed = true,
            hasTriggeredThisTrip = false
        )

        assertEquals("alarm_99", alarm.geofenceRequestId)
        assertEquals("Penn Station", alarm.name)
        assertEquals(500f, alarm.radius, 0.001f)
        assertTrue(alarm.isArmed)
        assertFalse(alarm.hasTriggeredThisTrip)
    }

    @Test
    fun testOneShotResetBehavior() {
        val triggered = TravelAlarm(
            id = 99L,
            name = "Penn Station",
            latitude = 40.7505,
            longitude = -73.9934,
            radius = 500f,
            isArmed = false,
            hasTriggeredThisTrip = true
        )

        val rearmed = triggered.copy(
            isArmed = true,
            hasTriggeredThisTrip = false
        )

        assertTrue(rearmed.isArmed)
        assertFalse(rearmed.hasTriggeredThisTrip)
    }

    @Test
    fun testVibrationOnlyMode() {
        val vibrationOnlyAlarm = TravelAlarm(
            id = 100L,
            name = "Quiet Stop",
            latitude = 40.7505,
            longitude = -73.9934,
            radius = 400f,
            vibrationOnly = true
        )

        assertTrue(vibrationOnlyAlarm.vibrationOnly)
    }

    @Test
    fun testCustomRingtoneSupport() {
        val defaultAlarm = TravelAlarm(
            id = 101L,
            name = "Terminal 1",
            latitude = 12.9716,
            longitude = 77.5946
        )
        assertEquals(null, defaultAlarm.ringtoneUri)
        assertEquals("Default Alarm Tone", defaultAlarm.ringtoneTitle)

        val customAlarm = defaultAlarm.copy(
            ringtoneUri = "content://media/internal/audio/media/42",
            ringtoneTitle = "Gentle Chime"
        )
        assertEquals("content://media/internal/audio/media/42", customAlarm.ringtoneUri)
        assertEquals("Gentle Chime", customAlarm.ringtoneTitle)
    }
}
