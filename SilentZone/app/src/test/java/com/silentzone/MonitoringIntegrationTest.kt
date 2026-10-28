package com.silentzone

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.location.ProximityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class MonitoringIntegrationTest {
    private lateinit var db: SilentZoneDatabase

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), SilentZoneDatabase::class.java
        ).allowMainThreadQueries().build()
    }
    @After fun close() = db.close()

    @Test fun zoneOnlyMonitoringSurvivesFinalAlarmTrigger() = runBlocking {
        val zoneId = db.silenceZoneDao().insert(SilenceZone(name = "Library", latitude = 10.0, longitude = 76.0))
        val alarmId = db.travelAlarmDao().insert(TravelAlarm(name = "Station", latitude = 10.0, longitude = 76.0))
        assertEquals(1, db.travelAlarmDao().claimTrigger(alarmId))
        assertTrue(ProximityPolicy.needsTracking(db.silenceZoneDao().getActiveZones().size, db.travelAlarmDao().getArmedAlarms().size))
        db.silenceZoneDao().updateActiveStatus(zoneId, false)
        assertFalse(ProximityPolicy.needsTracking(db.silenceZoneDao().getActiveZones().size, db.travelAlarmDao().getArmedAlarms().size))
    }

    @Test fun competingArrivalCallbacksClaimExactlyOnceAndCanRearm() = runBlocking {
        val dao = db.travelAlarmDao()
        val id = dao.insert(TravelAlarm(name = "Station", latitude = 10.0, longitude = 76.0))
        val claims = (1..8).map { async(Dispatchers.IO) { dao.claimTrigger(id) } }.awaitAll()
        assertEquals(1, claims.sum())
        assertTrue(dao.getAlarmById(id)!!.hasTriggeredThisTrip)
        assertFalse(dao.getAlarmById(id)!!.isArmed)
        dao.updateTriggeredStatus(id, hasTriggered = false, isArmed = true)
        assertEquals(1, dao.claimTrigger(id))
    }

    @Test fun disarmedOrDeletedAlarmCannotBeClaimed() = runBlocking {
        val dao = db.travelAlarmDao()
        val id = dao.insert(TravelAlarm(name = "Station", latitude = 10.0, longitude = 76.0, isArmed = false))
        assertEquals(0, dao.claimTrigger(id))
        dao.delete(dao.getAlarmById(id)!!)
        assertEquals(0, dao.claimTrigger(id))
    }
}
