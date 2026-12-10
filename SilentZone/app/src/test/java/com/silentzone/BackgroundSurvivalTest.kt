package com.silentzone

import android.app.ApplicationExitInfo
import com.silentzone.location.BackgroundHealth
import com.silentzone.location.StopCause
import com.silentzone.location.StopRecord
import com.silentzone.location.ProximityPolicy
import com.silentzone.location.ProximityPolicy.Stillness
import com.silentzone.location.ProximityPolicy.Tier
import com.silentzone.ui.permission.PermissionStatus
import com.silentzone.ui.permission.PhoneMaker
import com.silentzone.ui.permission.PhoneMakerSettings
import com.silentzone.ui.permission.Readiness
import com.silentzone.ui.permission.SetupStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSurvivalTest {

    // --- Resting GPS while the user is still ------------------------------------------------

    @Test fun stillOnlyAfterThreeMinutesWithoutSpeed() {
        assertFalse(ProximityPolicy.isStationary(179_999L, 0f))
        assertTrue(ProximityPolicy.isStationary(180_000L, 0f))
        assertTrue(ProximityPolicy.isStationary(600_000L, 0.5f))
        assertFalse("walking pace is not still", ProximityPolicy.isStationary(600_000L, 1.2f))
        assertTrue("missing speed reads as zero", ProximityPolicy.isStationary(600_000L, Float.NaN))
    }

    @Test fun sameSpotAllowsForTheFixError() {
        assertEquals(Stillness.SAME_SPOT, ProximityPolicy.compareToAnchor(25f, 10f))
        assertEquals(Stillness.SAME_SPOT, ProximityPolicy.compareToAnchor(60f, 80f))
        assertEquals(Stillness.MOVED, ProximityPolicy.compareToAnchor(45f, 10f))
    }

    @Test fun vagueFixesNeitherProveStillnessNorEndIt() {
        assertFalse(ProximityPolicy.provesStill(150f))
        // A 400 m Wi-Fi fix 200 m off could still be the same spot: keep resting.
        assertEquals(Stillness.UNKNOWN, ProximityPolicy.compareToAnchor(200f, 400f))
        // ...but 900 m off is a move even with 400 m of error.
        assertEquals(Stillness.MOVED, ProximityPolicy.compareToAnchor(900f, 400f))
        assertEquals(Stillness.UNKNOWN, ProximityPolicy.compareToAnchor(Float.NaN, 10f))
    }

    @Test fun restsOnlyWhenStillAndClearOfEveryEdge() {
        assertEquals(Tier.REST, ProximityPolicy.chooseTier(Tier.NEAR, false, true, false))
        assertEquals("a quiet place being held still rests", Tier.REST, ProximityPolicy.chooseTier(Tier.NEAR, true, true, false))
        assertEquals("a change may be due: GPS settles it first", Tier.NEAR, ProximityPolicy.chooseTier(Tier.NEAR, false, true, true))
        assertEquals(Tier.FAR, ProximityPolicy.chooseTier(Tier.FAR, false, true, true))
        assertEquals("held quiet and moving keeps GPS", Tier.NEAR, ProximityPolicy.chooseTier(Tier.FAR, true, false, false))
        assertEquals(Tier.MID, ProximityPolicy.chooseTier(Tier.MID, false, false, false))
    }

    @Test fun leavingRestIsAlwaysAnUpgrade() {
        // RealtimeLocationService upgrades at once when the wanted tier has a lower ordinal.
        assertTrue(Tier.values().all { it == Tier.REST || it.ordinal < Tier.REST.ordinal })
    }

    // --- Leash geofence ----------------------------------------------------------------------

    @Test fun leashFollowsTheUserWithoutChurning() {
        assertTrue("first fix sets it", ProximityPolicy.leashDue(Float.POSITIVE_INFINITY, 0L, 20f))
        assertFalse("not on a vague fix", ProximityPolicy.leashDue(Float.POSITIVE_INFINITY, 0L, 500f))
        assertFalse("not for a short move", ProximityPolicy.leashDue(200f, 600_000L, 20f))
        assertFalse("not more than every 2 min", ProximityPolicy.leashDue(800f, 60_000L, 20f))
        assertTrue(ProximityPolicy.leashDue(800f, 120_000L, 20f))
    }

    // --- Phone makers ------------------------------------------------------------------------

    @Test fun detectsMakersWithTheirOwnAppKillers() {
        assertEquals(PhoneMaker.COLOROS, PhoneMakerSettings.detect("realme", "realme"))
        assertEquals(PhoneMaker.COLOROS, PhoneMakerSettings.detect("OnePlus", "OnePlus"))
        assertEquals(PhoneMaker.COLOROS, PhoneMakerSettings.detect("OPPO", "OPPO"))
        assertEquals(PhoneMaker.XIAOMI, PhoneMakerSettings.detect("Xiaomi", "Redmi"))
        assertEquals(PhoneMaker.VIVO, PhoneMakerSettings.detect("vivo", "iQOO"))
        assertEquals(PhoneMaker.HUAWEI, PhoneMakerSettings.detect("HONOR", "HONOR"))
        assertEquals(PhoneMaker.SAMSUNG, PhoneMakerSettings.detect("samsung", "samsung"))
        assertNull(PhoneMakerSettings.detect("Google", "google"))
        assertNull(PhoneMakerSettings.detect(null, null))
    }

    @Test fun guidesNameTheBrandAndTheSwitches() {
        assertEquals("Realme", PhoneMakerSettings.brandName("realme", "realme"))
        assertEquals("Redmi", PhoneMakerSettings.brandName("Xiaomi", "Redmi"))
        val realme = PhoneMakerSettings.guide(PhoneMaker.COLOROS, "Realme", stopped = false)
        assertEquals("Let Hush run on your Realme", realme.title)
        assertTrue(realme.body.contains("Allow background activity"))
        // The exact labels on realme UI 4.0 (Android 13): App info → Battery usage.
        assertTrue(realme.body.contains("Allow auto-launch"))
        // Realme force-stops the app when these switches change (seen on the user's RMX3392).
        assertTrue(realme.body.contains("open it again afterwards"))
        // realme UI 4.0's "Ultra standby mode" closed Hush overnight with every other switch on.
        assertTrue(realme.body.contains("set Optimised standby to Off"))
        assertTrue(realme.body.contains("Don't optimise"))
        val stopped = PhoneMakerSettings.guide(PhoneMaker.COLOROS, "Realme", stopped = true)
        assertEquals("Your Realme stopped Hush", stopped.title)
    }

    @Test fun aRecordedStopSaysWhenAndHow() {
        // What the user's RMX3392 recorded: com.oplus.battery force-stopped Hush at 21:38.
        val forced = PhoneMakerSettings.guide(PhoneMaker.COLOROS, "Realme", true, "yesterday at 9:38 PM", StopCause.FORCE_STOPPED)
        assertEquals("Hush was closed yesterday at 9:38 PM", forced.title)
        // Android can't tell a Force stop tap from the battery manager, so the words don't blame.
        assertTrue(forced.body.startsWith("If you didn't close it yourself, your Realme's battery manager did."))
        assertTrue(forced.body.contains("Lock Hush in recent apps"))
        val memory = PhoneMakerSettings.guide(PhoneMaker.COLOROS, "Realme", true, "at 8:02 AM", StopCause.LOW_MEMORY)
        assertEquals("Your Realme closed Hush at 8:02 AM", memory.title)
        assertTrue(PhoneMakerSettings.guide(PhoneMaker.XIAOMI, "Redmi", false).body.contains("Lock Hush in recent apps"))
    }

    @Test fun stopTimeReadsLikeSpeech() {
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        fun at(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-12-09T09:00")
        assertEquals("at 8:10 AM", PhoneMakerSettings.stopTime(at("2026-12-09T08:10"), now, zone, "8:10 AM"))
        assertEquals("yesterday at 9:38 PM", PhoneMakerSettings.stopTime(at("2026-12-08T21:38"), now, zone, "9:38 PM"))
        assertEquals(
            "on 5 Dec at 9:38 PM",
            PhoneMakerSettings.stopTime(at("2026-12-05T21:38"), now, zone, "9:38 PM", java.util.Locale.UK)
        )
    }

    @Test fun onlyThePhonesStopsCount() {
        assertEquals(StopCause.FORCE_STOPPED, StopRecord.causeFor(ApplicationExitInfo.REASON_USER_REQUESTED))
        assertEquals(StopCause.LOW_MEMORY, StopRecord.causeFor(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertEquals(StopCause.BATTERY_USE, StopRecord.causeFor(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE))
        assertEquals(StopCause.OTHER, StopRecord.causeFor(ApplicationExitInfo.REASON_SIGNALED))
        assertNull("Hush's own crash", StopRecord.causeFor(ApplicationExitInfo.REASON_CRASH))
        assertNull("the user took a permission away", StopRecord.causeFor(ApplicationExitInfo.REASON_PERMISSION_CHANGE))
        assertNull("Hush stopped itself", StopRecord.causeFor(ApplicationExitInfo.REASON_EXIT_SELF))
    }

    @Test fun changingTheSwitchesIsNotAnInterruption() {
        val opened = 1_000_000L
        val window = BackgroundHealth.SWITCH_CHANGE_WINDOW_MS
        assertTrue(BackgroundHealth.fromSwitchChange(opened, stoppedAt = opened + 30_000L, now = opened + window * 4))
        assertFalse("stopped long after", BackgroundHealth.fromSwitchChange(opened, opened + window + 1, opened + window * 4))
        assertFalse("stopped before Hush sent them there", BackgroundHealth.fromSwitchChange(opened, opened - 1, opened + 60_000L))
        assertFalse("never sent there", BackgroundHealth.fromSwitchChange(0L, 5L, 10L))
        // No record (Android 10 and older): judge by when Hush was reopened.
        assertTrue(BackgroundHealth.fromSwitchChange(opened, null, opened + 60_000L))
    }

    // --- Interrupted detection ---------------------------------------------------------------

    @Test fun interruptedOnlyWhenTheTrackerShouldHaveBeenRunning() {
        assertTrue(BackgroundHealth.wasInterrupted(trackingWanted = true, canRunInBackground = true, trackerRunning = false))
        assertFalse(BackgroundHealth.wasInterrupted(trackingWanted = true, canRunInBackground = true, trackerRunning = true))
        assertFalse("nothing enabled", BackgroundHealth.wasInterrupted(trackingWanted = false, canRunInBackground = true, trackerRunning = false))
        assertFalse("permission taken away, not the phone", BackgroundHealth.wasInterrupted(trackingWanted = true, canRunInBackground = false, trackerRunning = false))
        assertFalse(
            "just rebooted or updated: the tracker may still be starting",
            BackgroundHealth.wasInterrupted(trackingWanted = true, canRunInBackground = true, trackerRunning = false, inGracePeriod = true)
        )
    }

    // --- Setup steps -------------------------------------------------------------------------

    private fun status(
        battery: Boolean = true,
        restricted: Boolean = false,
        maker: Boolean = false,
        notifications: Boolean = true
    ) = PermissionStatus(
        isLocationEnabled = true, hasFineLocation = true, hasBackgroundLocation = true,
        hasNotificationPermission = notifications, canUseFullScreenIntent = true,
        hasNotificationPolicyAccess = true, dndAccessAvailable = true,
        isBatteryOptimizationIgnored = battery, isBackgroundRestricted = restricted,
        phoneMakerStepPending = maker
    )

    @Test fun keepingHushRunningIsRequired() {
        assertTrue(SetupStep.BATTERY.required)
        assertTrue(SetupStep.BACKGROUND_RESTRICTED.required)
        assertTrue(SetupStep.PHONE_MAKER.required)
        assertEquals(listOf(SetupStep.BATTERY), status(battery = false).pendingSteps)
    }

    @Test fun headlineKnowsWhenHushCannotWork() {
        assertEquals(Readiness.READY, status().readiness)
        assertEquals(Readiness.AT_RISK, status(battery = false).readiness)
        assertEquals(Readiness.AT_RISK, status(maker = true).readiness)
        assertEquals(Readiness.PAUSED, status().copy(hasBackgroundLocation = false).readiness)
        assertEquals(Readiness.PAUSED, status().copy(isLocationEnabled = false).readiness)
    }

    @Test fun skippedOptionalStepsReturnWhenNeeded() {
        val missingBoth = status().copy(canUseFullScreenIntent = false, hasNotificationPolicyAccess = false)
        val skipped = setOf(SetupStep.FULL_SCREEN_ALERTS.name, SetupStep.DND_ACCESS.name)
        assertTrue("skipped and not needed: stays away", missingBoth.visibleSteps(skipped, emptySet()).isEmpty())
        assertEquals(
            "a trip is armed: lock-screen alarms come back",
            listOf(SetupStep.FULL_SCREEN_ALERTS),
            missingBoth.visibleSteps(skipped, setOf(SetupStep.FULL_SCREEN_ALERTS))
        )
        assertFalse("needed now: no Not now", PermissionStatus.canSkip(SetupStep.FULL_SCREEN_ALERTS, setOf(SetupStep.FULL_SCREEN_ALERTS)))
        assertTrue(PermissionStatus.canSkip(SetupStep.DND_ACCESS, emptySet()))
        assertFalse("required steps never skip", PermissionStatus.canSkip(SetupStep.BATTERY, emptySet()))
    }

    @Test fun pausedNoticeAtMostOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue("never shown", BackgroundHealth.pausedNoticeDue(0L, 1_000L))
        assertFalse(BackgroundHealth.pausedNoticeDue(10_000L, 10_000L + day - 1))
        assertTrue(BackgroundHealth.pausedNoticeDue(10_000L, 10_000L + day))
        assertTrue("clock moved back", BackgroundHealth.pausedNoticeDue(10_000L, 5_000L))
    }

    @Test fun backgroundStepsComeInOrderAfterNotifications() {
        assertEquals(
            listOf(SetupStep.NOTIFICATIONS, SetupStep.BACKGROUND_RESTRICTED, SetupStep.BATTERY, SetupStep.PHONE_MAKER),
            status(battery = false, restricted = true, maker = true, notifications = false).pendingSteps
        )
        assertTrue(status().pendingSteps.isEmpty())
    }
}
