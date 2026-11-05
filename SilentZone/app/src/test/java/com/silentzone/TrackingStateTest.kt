package com.silentzone

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.ZoneTrackingState
import com.silentzone.data.places.DeletedPlacesStore
import com.silentzone.location.ZoneTransitions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class TrackingStateTest {
    private lateinit var context: Context
    private lateinit var db: SilentZoneDatabase

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SilentZoneDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    @Test fun dwellTimerSurvivesRestartsAndReRegistration() = runBlocking {
        val zone = SilenceZone(id = 1, name = "Chapel", latitude = 10.0, longitude = 76.0, dwellMinutes = 5)
        db.silenceZoneDao().insert(zone)
        val start = 1_000_000L
        val deadline = ZoneTransitions.dwellDeadline(db, zone, start)
        assertEquals(start + 5 * 60_000L, deadline)

        // Two minutes later (new process, re-registered geofence, watchdog...): same deadline.
        assertEquals(deadline, ZoneTransitions.dwellDeadline(db, zone, start + 2 * 60_000L))
    }

    @Test fun abandonedDwellTimerIsNotReused() = runBlocking {
        val zone = SilenceZone(id = 1, name = "Chapel", latitude = 10.0, longitude = 76.0, dwellMinutes = 5)
        db.silenceZoneDao().insert(zone)
        val old = ZoneTransitions.dwellDeadline(db, zone, 0L)
        // A week later the old timer must not silence the phone instantly.
        val now = 7 * 24 * 3_600_000L
        val fresh = ZoneTransitions.dwellDeadline(db, zone, now)
        assertNotEquals(old, fresh)
        assertEquals(now + 5 * 60_000L, fresh)
    }

    @Test fun leavingClearsTheDwellTimer() = runBlocking {
        val zone = SilenceZone(id = 1, name = "Chapel", latitude = 10.0, longitude = 76.0, dwellMinutes = 5)
        db.silenceZoneDao().insert(zone)
        ZoneTransitions.dwellDeadline(db, zone, 0L)
        ZoneTransitions.markOutside(db, zone.id, 60_000L)
        assertEquals(ZoneTrackingState.State.OUTSIDE, db.zoneTrackingStateDao().get(zone.id)?.state)
        assertEquals(120_000L + 5 * 60_000L, ZoneTransitions.dwellDeadline(db, zone, 120_000L))
    }

    @Test fun disabledZoneCannotStayMarkedSilenced() = runBlocking {
        val dao = db.silenceZoneDao()
        val id = dao.insert(SilenceZone(name = "Office", latitude = 1.0, longitude = 1.0, isActive = false, currentlySilenced = true))
        dao.clearSilenceOnInactiveZones()
        assertFalse(dao.getZoneById(id)!!.currentlySilenced)
    }

    @Test fun deletingOnePlaceDoesNotHideOthersWithNonLatinNames() {
        DeletedPlacesStore.markPlaceDeleted(context, "ശ്രീകൃഷ്ണ ക്ഷേത്രം", 10.0, 76.0)
        assertTrue(DeletedPlacesStore.isPlaceDeleted(context, "ശ്രീകൃഷ്ണ ക്ഷേത്രം", 10.0005, 76.0))
        // Different temple, different spot.
        assertFalse(DeletedPlacesStore.isPlaceDeleted(context, "ദേവീ ക്ഷേത്രം", 10.01, 76.01))
        // Same chain name far away (another branch) stays visible.
        DeletedPlacesStore.markPlaceDeleted(context, "Indian Coffee House", 10.0, 76.0)
        assertFalse(DeletedPlacesStore.isPlaceDeleted(context, "Indian Coffee House", 10.1, 76.1))

        DeletedPlacesStore.unmarkPlaceDeleted(context, "Indian Coffee House", 10.0, 76.0)
        DeletedPlacesStore.unmarkPlaceDeleted(context, "ശ്രീകൃഷ്ണ ക്ഷേത്രം", 10.0, 76.0)
        assertFalse(DeletedPlacesStore.isPlaceDeleted(context, "Indian Coffee House", 10.0, 76.0))
    }
}
