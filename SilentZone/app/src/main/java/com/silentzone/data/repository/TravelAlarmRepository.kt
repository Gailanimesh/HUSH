package com.silentzone.data.repository

import com.silentzone.data.db.TravelAlarmDao
import com.silentzone.data.model.TravelAlarm
import com.silentzone.geofence.GeofenceManager
import kotlinx.coroutines.flow.Flow

/** Only one arrival alarm is armed at a time: arming one disarms (and unregisters) the rest. */
class TravelAlarmRepository(
    private val travelAlarmDao: TravelAlarmDao,
    private val geofenceManager: GeofenceManager
) {

    val allAlarms: Flow<List<TravelAlarm>> = travelAlarmDao.getAllAlarms()

    suspend fun getArmedAlarms(): List<TravelAlarm> = travelAlarmDao.getArmedAlarms()

    suspend fun insertAlarm(alarm: TravelAlarm): Long {
        val id = travelAlarmDao.insert(alarm.copy(id = 0L))
        val created = alarm.copy(id = id)
        if (created.isArmed && !created.hasTriggeredThisTrip) arm(created)
        return id
    }

    suspend fun updateAlarm(alarm: TravelAlarm) {
        travelAlarmDao.update(alarm)
        if (alarm.isArmed && !alarm.hasTriggeredThisTrip) arm(alarm)
        else geofenceManager.removeTravelAlarmGeofence(alarm.id)
    }

    suspend fun setArmed(alarm: TravelAlarm, armed: Boolean) {
        if (armed) {
            // Arming a finished trip starts a new one.
            travelAlarmDao.updateTriggeredStatus(alarm.id, hasTriggered = false, isArmed = true)
            arm(alarm.copy(isArmed = true, hasTriggeredThisTrip = false))
        } else {
            travelAlarmDao.updateArmedStatus(alarm.id, false)
            geofenceManager.removeTravelAlarmGeofence(alarm.id)
        }
    }

    suspend fun deleteAlarm(alarm: TravelAlarm) {
        geofenceManager.removeTravelAlarmGeofence(alarm.id)
        travelAlarmDao.delete(alarm)
    }

    suspend fun syncGeofences() {
        travelAlarmDao.getArmedAlarms().forEach { geofenceManager.addTravelAlarmGeofence(it) }
    }

    private suspend fun arm(alarm: TravelAlarm) {
        travelAlarmDao.getArmedAlarms()
            .filter { it.id != alarm.id }
            .forEach { geofenceManager.removeTravelAlarmGeofence(it.id) }
        travelAlarmDao.disarmOtherAlarms(alarm.id)
        geofenceManager.addTravelAlarmGeofence(alarm)
    }
}
