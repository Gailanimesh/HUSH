package com.silentzone

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.silentzone.sound.SoundProfileManager
import com.silentzone.sound.ZoneSoundMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class SoundProfileManagerTest {

    private lateinit var context: Context
    private lateinit var audio: AudioManager
    private lateinit var notifications: NotificationManager
    private lateinit var sound: SoundProfileManager

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        audio = context.getSystemService(AudioManager::class.java)
        notifications = context.getSystemService(NotificationManager::class.java)
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        sound = SoundProfileManager(context)
        sound.resetAllSilencing()
    }

    // The manager learns how the (shadow) phone behaves; don't let that leak into other tests.
    @org.junit.After fun forgetSilentBehaviour() = com.silentzone.sound.SilentBehaviour.resetForTests()

    @Test fun exitRestoresVibrateWhenPhoneWasOnVibrateBefore() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertTrue(sound.captureAndApplyZone(1L, ZoneSoundMode.SILENT))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)

        sound.releaseZoneAndRestore(1L)
        assertEquals("Exit must not force the ringer to Normal", AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
        assertFalse(sound.isAppSilencing())
    }

    @Test fun exitRestoresRingVolume() {
        audio.setStreamVolume(AudioManager.STREAM_RING, 3, 0)
        sound.captureAndApplyZone(1L, ZoneSoundMode.VIBRATE)
        audio.setStreamVolume(AudioManager.STREAM_RING, 0, 0)

        sound.releaseZoneAndRestore(1L)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_RING))
    }

    @Test fun usersOwnDoNotDisturbSurvivesAZoneVisit() {
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        sound.captureAndApplyZone(1L, ZoneSoundMode.VIBRATE)
        sound.releaseZoneAndRestore(1L)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)
    }

    @Test fun overlappingZonesKeepTheStrictestModeUntilTheLastOneLeaves() {
        sound.captureAndApplyZone(1L, ZoneSoundMode.DO_NOT_DISTURB)
        sound.captureAndApplyZone(2L, ZoneSoundMode.VIBRATE)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)

        sound.releaseZoneAndRestore(1L)
        assertTrue(sound.isAppSilencing())
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)

        sound.releaseZoneAndRestore(2L)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertFalse(sound.isAppSilencing())
    }

    @Test fun silentOutranksDndAndHandsBackTheUsualRingerWhenItLeaves() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        sound.captureAndApplyZone(1L, ZoneSoundMode.DO_NOT_DISTURB)
        sound.captureAndApplyZone(2L, ZoneSoundMode.SILENT)
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)

        sound.releaseZoneAndRestore(2L)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)

        sound.releaseZoneAndRestore(1L)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
    }

    @Test fun silentIsNamedForWhatThisPhoneDoes() {
        // Until Hush has seen a Silent place, assume stock Android, which turns DND on with it.
        assertEquals("Silent + DND", ZoneSoundMode.getLabel(ZoneSoundMode.SILENT))
        // This (shadow) phone silences without turning DND on: from now on it is plain Silent.
        sound.captureAndApplyZone(1L, ZoneSoundMode.SILENT)
        assertEquals("Silent", ZoneSoundMode.getLabel(ZoneSoundMode.SILENT))
        assertEquals("silent", ZoneSoundMode.inSentence(ZoneSoundMode.SILENT))
    }

    @Test fun silentFallsBackToVibrateWithoutDndAccess() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(false)
        assertTrue(sound.captureAndApplyZone(1L, ZoneSoundMode.SILENT))
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
    }

    @Test fun pruningStaleHoldsRestoresSound() {
        sound.captureAndApplyZone(7L, ZoneSoundMode.VIBRATE)
        sound.pruneHolds(emptySet())
        assertFalse(sound.isAppSilencing())
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }
}
