package com.silentzone

import android.media.AudioManager
import com.silentzone.data.model.SilenceZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceZoneModelTest {

    @Test
    fun testGeofenceRequestId() {
        val zone = SilenceZone(
            id = 42L,
            name = "St. Mary's Church",
            latitude = 40.7128,
            longitude = -74.0060,
            radius = 150f,
            dwellMinutes = 10,
            isActive = true,
            currentlySilenced = false,
            priorRingerMode = AudioManager.RINGER_MODE_NORMAL
        )

        assertEquals("zone_42", zone.geofenceRequestId)
        assertEquals("St. Mary's Church", zone.name)
        assertEquals(150f, zone.radius, 0.001f)
        assertEquals(10, zone.dwellMinutes)
        assertTrue(zone.isActive)
    }

    @Test
    fun testMinimumDwellAndRadiusConstraints() {
        val zone = SilenceZone(
            id = 1L,
            name = "Cinema",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 100f,
            dwellMinutes = 5
        )

        assertTrue("Radius should be at least 100m per PRD §4.2", zone.radius >= 100f)
        assertTrue("Dwell period should be non-negative", zone.dwellMinutes >= 0)
    }

    @Test
    fun testTargetModeAndImmediateDwell() {
        val immediateSilentZone = SilenceZone(
            id = 2L,
            name = "Quiet Office",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 120f,
            dwellMinutes = 0,
            targetMode = AudioManager.RINGER_MODE_SILENT
        )

        assertEquals(0, immediateSilentZone.dwellMinutes)
        assertEquals(AudioManager.RINGER_MODE_SILENT, immediateSilentZone.targetMode)
    }

    @Test
    fun testDoNotDisturbSoundMode() {
        val dndZone = SilenceZone(
            id = 3L,
            name = "Examination Hall",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 150f,
            dwellMinutes = 0,
            targetMode = com.silentzone.sound.ZoneSoundMode.DO_NOT_DISTURB
        )

        assertEquals(com.silentzone.sound.ZoneSoundMode.DO_NOT_DISTURB, dndZone.targetMode)
        assertEquals(3, dndZone.targetMode)
    }

    @Test
    fun testUniversalSoundModesAndLegacyNormalization() {
        val silentZone = SilenceZone(
            id = 2L,
            name = "Library",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 150f,
            targetMode = com.silentzone.sound.ZoneSoundMode.SILENT
        )
        val vibrateZone = SilenceZone(
            id = 3L,
            name = "Cinema",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 150f,
            targetMode = com.silentzone.sound.ZoneSoundMode.VIBRATE
        )
        val dndZone = SilenceZone(
            id = 4L,
            name = "Meditation Center",
            latitude = 12.9716,
            longitude = 77.5946,
            radius = 150f,
            targetMode = com.silentzone.sound.ZoneSoundMode.DO_NOT_DISTURB
        )

        assertEquals("Silent + DND", com.silentzone.sound.ZoneSoundMode.getLabel(silentZone.targetMode))
        assertEquals("Vibrate", com.silentzone.sound.ZoneSoundMode.getLabel(vibrateZone.targetMode))
        assertEquals("Do Not Disturb", com.silentzone.sound.ZoneSoundMode.getLabel(dndZone.targetMode))

        // Verify legacy mode 4 and 5 normalize cleanly to Do Not Disturb
        assertEquals("Do Not Disturb", com.silentzone.sound.ZoneSoundMode.getLabel(4))
        assertEquals("Do Not Disturb", com.silentzone.sound.ZoneSoundMode.getLabel(5))
    }
}
