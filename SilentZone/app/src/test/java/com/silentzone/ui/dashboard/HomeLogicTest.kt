package com.silentzone.ui.dashboard

import android.media.AudioManager
import androidx.compose.ui.unit.dp
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.permission.Readiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLogicTest {

    private fun zone(name: String, mode: Int = ZoneSoundMode.VIBRATE, active: Boolean = true, quiet: Boolean = false) =
        SilenceZone(name = name, latitude = 12.97, longitude = 77.59, targetMode = mode, isActive = active, currentlySilenced = quiet)

    private fun sound(ringer: Int = AudioManager.RINGER_MODE_NORMAL, dnd: Boolean = false, quiet: List<SilenceZone> = emptyList()) =
        SoundState(ringer, dnd, quiet)

    // --- Hero copy ---

    @Test
    fun ringerOnWithNothingSavedInvitesAPlace() {
        val copy = heroCopy(sound(), activeZones = 0)
        assertEquals(HeroKind.RINGER, copy.kind)
        assertEquals("Ringer on", copy.headline)
        assertEquals("Save a place and Hush will quiet your phone whenever you're there.", copy.detail)
    }

    @Test
    fun detailCountsSavedPlaces() {
        assertEquals("Hush will quiet it at your saved place.", heroCopy(sound(), activeZones = 1).detail)
        assertEquals("Hush will quiet it at 3 saved places.", heroCopy(sound(), activeZones = 3).detail)
    }

    @Test
    fun quietHeadlineHoldsOnlyTheName() {
        val copy = heroCopy(sound(quiet = listOf(zone("St. Mary's Church North Gate"))), activeZones = 1)
        assertEquals(HeroKind.QUIET, copy.kind)
        assertEquals("Quiet at St. Mary's Church North Gate", copy.headline)
        assertEquals("Vibrate until you leave. Your earlier settings come back after.", copy.detail)
    }

    @Test
    fun otherQuietPlacesAreCountedInTheDetail() {
        val one = heroCopy(sound(quiet = listOf(zone("Library", ZoneSoundMode.SILENT), zone("Office"))), activeZones = 2)
        assertEquals("Quiet at Library", one.headline)
        assertEquals("Silent + DND until you leave. Also quiet at 1 more place. Your earlier settings come back after.", one.detail)

        val three = heroCopy(sound(quiet = listOf(zone("A"), zone("B"), zone("C"), zone("D"))), activeZones = 4)
        assertEquals("Vibrate until you leave. Also quiet at 3 more places. Your earlier settings come back after.", three.detail)
    }

    @Test
    fun quietOutranksTheRingerAndDnd() {
        val copy = heroCopy(sound(ringer = AudioManager.RINGER_MODE_SILENT, dnd = true, quiet = listOf(zone("Cinema"))), 1)
        assertEquals(HeroKind.QUIET, copy.kind)
    }

    @Test
    fun ringerStatesHaveTheirOwnKinds() {
        assertEquals(HeroKind.DND, heroCopy(sound(dnd = true), 0).kind)
        assertEquals("Do Not Disturb is on", heroCopy(sound(dnd = true), 0).headline)
        assertEquals(HeroKind.SILENT, heroCopy(sound(ringer = AudioManager.RINGER_MODE_SILENT), 0).kind)
        assertEquals(HeroKind.VIBRATE, heroCopy(sound(ringer = AudioManager.RINGER_MODE_VIBRATE), 0).kind)
    }

    @Test
    fun aNewNameOrCountKeepsTheKind() {
        // The words animate only when the kind changes; these just update in place.
        val before = heroCopy(sound(quiet = listOf(zone("Library"))), 1)
        val after = heroCopy(sound(quiet = listOf(zone("Office"), zone("Library"))), 2)
        assertEquals(before.kind, after.kind)
    }

    @Test
    fun heroSaysPlainlyWhenSetupStopsHush() {
        val paused = heroCopy(sound(), activeZones = 2, readiness = Readiness.PAUSED)
        assertEquals("Paused. Hush can't watch your places or trips until you finish the step below.", paused.detail)
        assertEquals(Readiness.PAUSED, paused.caution)
        assertEquals(HeroKind.RINGER, paused.kind)

        val atRisk = heroCopy(sound(), activeZones = 0, readiness = Readiness.AT_RISK, tripArmed = true)
        assertEquals(
            "Your phone may stop Hush in the background. Finish the step below so places and trips keep working.",
            atRisk.detail
        )
    }

    @Test
    fun heroCautionNeedsSomethingToWatchAndYieldsToQuiet() {
        // Nothing on to watch: the usual invitation, no warning.
        val idle = heroCopy(sound(), activeZones = 0, readiness = Readiness.PAUSED)
        assertEquals("Save a place and Hush will quiet your phone whenever you're there.", idle.detail)
        assertEquals(null, idle.caution)
        // Already quiet at a place: that is what the hero is about.
        val quiet = heroCopy(sound(quiet = listOf(zone("Library"))), activeZones = 1, readiness = Readiness.PAUSED)
        assertEquals("Vibrate until you leave. Your earlier settings come back after.", quiet.detail)
        assertEquals(null, heroCopy(sound(), activeZones = 1, readiness = Readiness.READY).caution)
    }

    // --- Row status ---

    @Test
    fun zoneStatusFollowsWhatTheRowShows() {
        assertEquals(ZoneStatus.PAUSED, zoneStatus(zone("A", active = false, quiet = true), located = true))
        assertEquals(ZoneStatus.QUIET, zoneStatus(zone("A", quiet = true), located = true))
        assertEquals(ZoneStatus.DISTANCE, zoneStatus(zone("A"), located = true))
        assertEquals(ZoneStatus.WATCHING, zoneStatus(zone("A"), located = false))
    }

    @Test
    fun tripStatusFollowsWhatTheRowShows() {
        val trip = TravelAlarm(name = "Indiranagar Metro", latitude = 12.97, longitude = 77.64)
        assertEquals(TripStatus.ARRIVED, tripStatus(trip.copy(hasTriggeredThisTrip = true), located = true))
        assertEquals(TripStatus.OFF, tripStatus(trip.copy(isArmed = false), located = true))
        assertEquals(TripStatus.DISTANCE, tripStatus(trip, located = true))
        assertEquals(TripStatus.ON, tripStatus(trip, located = false))
    }

    @Test
    fun rowsSayWhenSetupStopsHushWatching() {
        assertEquals(ZoneStatus.UNWATCHED, zoneStatus(zone("A"), located = true, cantWatch = true))
        // Paused and quiet places say so first.
        assertEquals(ZoneStatus.PAUSED, zoneStatus(zone("A", active = false), located = true, cantWatch = true))
        assertEquals(ZoneStatus.QUIET, zoneStatus(zone("A", quiet = true), located = true, cantWatch = true))

        val trip = TravelAlarm(name = "Indiranagar Metro", latitude = 12.97, longitude = 77.64)
        assertEquals(TripStatus.WONT_RING, tripStatus(trip, located = true, cantWatch = true))
        // Only an armed trip warns.
        assertEquals(TripStatus.OFF, tripStatus(trip.copy(isArmed = false), located = true, cantWatch = true))
        assertEquals(TripStatus.ARRIVED, tripStatus(trip.copy(hasTriggeredThisTrip = true), located = true, cantWatch = true))
    }

    // --- Pinned tabs and the status scrim ---

    @Test
    fun tabsPinOnceTheyReachThePinnedSpot() {
        assertFalse(shouldPinTabs(tabsOffset = 400, firstVisibleIndex = 0, tabsIndex = 1, pinAtPx = 0))
        assertTrue(shouldPinTabs(tabsOffset = 0, firstVisibleIndex = 0, tabsIndex = 1, pinAtPx = 0))
        // A tall notch: they pin while their top gap is still under the bar.
        assertTrue(shouldPinTabs(tabsOffset = 40, firstVisibleIndex = 1, tabsIndex = 1, pinAtPx = 48))
    }

    @Test
    fun tabsScrolledOutOfViewStayPinned() {
        assertTrue(shouldPinTabs(tabsOffset = null, firstVisibleIndex = 5, tabsIndex = 2, pinAtPx = 0))
        assertFalse(shouldPinTabs(tabsOffset = null, firstVisibleIndex = 0, tabsIndex = 2, pinAtPx = 0))
    }

    @Test
    fun scrimFadesInOverOneBarOfScroll() {
        assertEquals(0f, statusScrimAlpha(0, 0, barHeightPx = 96f), 0f)
        assertEquals(0.5f, statusScrimAlpha(0, 48, barHeightPx = 96f), 0.0001f)
        assertEquals(1f, statusScrimAlpha(0, 500, barHeightPx = 96f), 0f)
        assertEquals(1f, statusScrimAlpha(3, 0, barHeightPx = 96f), 0f)
    }

    @Test
    fun noBarNoScrim() {
        // A floating window in desktop mode has no status bar.
        assertEquals(0f, statusScrimAlpha(0, 200, barHeightPx = 0f), 0f)
    }

    // --- Tabs ---

    @Test
    fun indicatorSitsUnderTheStartOfTheLabel() {
        assertEquals(112f, indicatorStart(cellLeft = 100f, cellWidth = 200f, labelInset = 12f, indicatorWidth = 20f, rtl = false), 0f)
        // Right to left, the label starts on the right.
        assertEquals(268f, indicatorStart(cellLeft = 100f, cellWidth = 200f, labelInset = 12f, indicatorWidth = 20f, rtl = true), 0f)
    }

    // --- Trip strip ---

    @Test
    fun tripStripStacksWhenNarrowOrTextIsLarge() {
        assertFalse(tripStripStacked(312.dp, fontScale = 1f))
        assertTrue(tripStripStacked(280.dp, fontScale = 1f))
        assertTrue(tripStripStacked(400.dp, fontScale = 1.5f))
        assertFalse(tripStripStacked(400.dp, fontScale = 1.3f))
    }

    // --- Cold-start intro ---

    @Test
    fun introStartsHiddenAndEndsInPlace() {
        (0..2).forEach { group ->
            assertEquals(0f, introProgress(0f, group), 0f)
            assertEquals(1f, introProgress(1f, group), 0.0001f)
        }
    }

    @Test
    fun introGroupsFollowEachOther() {
        val time = 0.3f // 120 ms in
        val hero = introProgress(time, 0)
        val tabs = introProgress(time, 1)
        val rows = introProgress(time, 2)
        assertTrue(hero > tabs)
        assertTrue(tabs > rows)
        assertEquals(0f, rows, 0.001f) // the rows wait 120 ms
    }

    @Test
    fun introIsOverWithinHalfASecond() {
        assertEquals(400, INTRO_DURATION)
    }
}
