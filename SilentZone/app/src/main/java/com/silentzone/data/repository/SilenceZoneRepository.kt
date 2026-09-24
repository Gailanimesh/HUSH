package com.silentzone.data.repository

import com.silentzone.data.db.SilenceZoneDao
import com.silentzone.data.model.SilenceZone
import com.silentzone.geofence.GeofenceManager
import com.silentzone.sound.SoundProfileManager
import kotlinx.coroutines.flow.Flow

class SilenceZoneRepository(
    private val silenceZoneDao: SilenceZoneDao,
    private val geofenceManager: GeofenceManager,
    private val soundProfileManager: SoundProfileManager
) {

    val allZones: Flow<List<SilenceZone>> = silenceZoneDao.getAllZones()
    val manualZones: Flow<List<SilenceZone>> = silenceZoneDao.getManualZones()

    suspend fun getActiveZones(): List<SilenceZone> = silenceZoneDao.getActiveZones()
    suspend fun getActiveManualZones(): List<SilenceZone> = silenceZoneDao.getActiveManualZones()
    suspend fun purgeAutoDetectedZones(): Int = silenceZoneDao.purgeAutoDetectedZones()

    suspend fun getZoneById(id: Long): SilenceZone? = silenceZoneDao.getZoneById(id)

    suspend fun insertZone(zone: SilenceZone): Long {
        val id = silenceZoneDao.insert(zone)
        val created = zone.copy(id = id)
        if (created.isActive) {
            geofenceManager.addSilenceZoneGeofence(created)
        }
        return id
    }

    suspend fun updateZone(zone: SilenceZone) {
        silenceZoneDao.update(zone)
        if (zone.isActive) {
            geofenceManager.addSilenceZoneGeofence(zone)
        } else {
            geofenceManager.removeSilenceZoneGeofence(zone.id)
        }
    }

    suspend fun toggleActive(zone: SilenceZone) {
        val newStatus = !zone.isActive
        silenceZoneDao.updateActiveStatus(zone.id, newStatus)
        if (newStatus) {
            geofenceManager.addSilenceZoneGeofence(zone.copy(isActive = true))
        } else {
            geofenceManager.removeSilenceZoneGeofence(zone.id)
            if (zone.currentlySilenced) {
                // If zone was currently muting the device, release and restore sound
                val otherSilenced = silenceZoneDao.getSilencedZones().filter { it.id != zone.id }
                soundProfileManager.releaseZoneAndRestore(zone.id, forceFullRestore = otherSilenced.isEmpty())
                silenceZoneDao.updateSilenceState(zone.id, false, zone.priorRingerMode)
            }
        }
    }

    suspend fun manualCancelSilence(zone: SilenceZone) {
        if (zone.currentlySilenced) {
            val otherSilenced = silenceZoneDao.getSilencedZones().filter { it.id != zone.id }
            soundProfileManager.releaseZoneAndRestore(zone.id, forceFullRestore = otherSilenced.isEmpty())
            silenceZoneDao.updateSilenceState(zone.id, false, zone.priorRingerMode)
        }
    }

    suspend fun deleteZone(zone: SilenceZone) {
        try {
            geofenceManager.removeSilenceZoneGeofence(zone.id)
        } catch (e: Exception) {
            android.util.Log.w("SilenceZoneRepo", "Non-fatal error removing geofence: ${e.message}")
        }
        try {
            if (zone.currentlySilenced) {
                val otherSilenced = silenceZoneDao.getSilencedZones().filter { it.id != zone.id }
                soundProfileManager.releaseZoneAndRestore(zone.id, forceFullRestore = otherSilenced.isEmpty())
            }
        } catch (e: Exception) {
            android.util.Log.w("SilenceZoneRepo", "Non-fatal error restoring sound: ${e.message}")
        }
        // ALWAYS delete from database under all circumstances
        silenceZoneDao.delete(zone)
    }

    suspend fun syncGeofences() {
        val activeZones = silenceZoneDao.getActiveZones()
        for (zone in activeZones) {
            geofenceManager.addSilenceZoneGeofence(zone)
        }
    }
}
