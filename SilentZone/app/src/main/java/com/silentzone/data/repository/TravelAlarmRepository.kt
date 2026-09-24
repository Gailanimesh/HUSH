package com.silentzone.data.repository

import com.silentzone.data.db.TravelAlarmDao
import com.silentzone.data.model.TravelAlarm
import com.silentzone.geofence.GeofenceManager
import kotlinx.coroutines.flow.Flow

class TravelAlarmRepository(
    private val travelAlarmDao: TravelAlarmDao,
    private val geofenceManager: GeofenceManager
) {

    val allAlarms: Flow<List<TravelAlarm>> = travelAlarmDao.getAllAlarms()

    suspend fun getArmedAlarms(): List<TravelAlarm> = travelAlarmDao.getArmedAlarms()

    suspend fun getAlarmById(id: Long): TravelAlarm? = travelAlarmDao.getAlarmById(id)

    suspend fun insertAlarm(alarm: TravelAlarm): Long {
        val id = travelAlarmDao.insert(alarm)
        val created = alarm.copy(id = id)
        if (created.isArmed && !created.hasTriggeredThisTrip) {
            // Disarm other alarms to satisfy "only one armed per trip"
            travelAlarmDao.disarmOtherAlarms(id)
            geofenceManager.addTravelAlarmGeofence(created)
        }
        return id
    }

    suspend fun updateAlarm(alarm: TravelAlarm) {
        travelAlarmDao.update(alarm)
        if (alarm.isArmed && !alarm.hasTriggeredThisTrip) {
            travelAlarmDao.disarmOtherAlarms(alarm.id)
            geofenceManager.addTravelAlarmGeofence(alarm)
        } else {
            geofenceManager.removeTravelAlarmGeofence(alarm.id)
        }
    }

    suspend fun toggleArmed(alarm: TravelAlarm) {
        val newArmed = !alarm.isArmed
        if (newArmed) {
            // Disarm others per PRD: only one armed per trip
            travelAlarmDao.disarmOtherAlarms(alarm.id)
            travelAlarmDao.updateArmedStatus(alarm.id, true)
            if (!alarm.hasTriggeredThisTrip) {
                geofenceManager.addTravelAlarmGeofence(alarm.copy(isArmed = true))
            }
        } else {
            travelAlarmDao.updateArmedStatus(alarm.id, false)
            geofenceManager.removeTravelAlarmGeofence(alarm.id)
        }
    }

    suspend fun resetAlarm(alarm: TravelAlarm) {
        // Clear triggered status and arm
        travelAlarmDao.disarmOtherAlarms(alarm.id)
        travelAlarmDao.updateTriggeredStatus(alarm.id, hasTriggered = false, isArmed = true)
        geofenceManager.addTravelAlarmGeofence(alarm.copy(isArmed = true, hasTriggeredThisTrip = false))
    }

    suspend fun deleteAlarm(alarm: TravelAlarm) {
        try {
            geofenceManager.removeTravelAlarmGeofence(alarm.id)
        } catch (e: Exception) {
            android.util.Log.w("TravelAlarmRepo", "Non-fatal error removing alarm geofence: ${e.message}")
        }
        // ALWAYS delete from database under all circumstances
        travelAlarmDao.delete(alarm)
    }

    suspend fun markTriggered(id: Long) {
        travelAlarmDao.updateTriggeredStatus(id, hasTriggered = true, isArmed = false)
        geofenceManager.removeTravelAlarmGeofence(id)
    }

    suspend fun syncGeofences() {
        val armedAlarms = travelAlarmDao.getArmedAlarms()
        for (alarm in armedAlarms) {
            geofenceManager.addTravelAlarmGeofence(alarm)
        }
    }
}
