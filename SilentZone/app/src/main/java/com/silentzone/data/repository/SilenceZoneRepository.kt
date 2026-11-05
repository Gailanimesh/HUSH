package com.silentzone.data.repository

import com.silentzone.data.db.SilenceZoneDao
import com.silentzone.data.db.ZoneTrackingStateDao
import com.silentzone.data.model.SilenceZone
import com.silentzone.geofence.GeofenceManager
import com.silentzone.location.RealtimeLocationService
import com.silentzone.sound.SoundProfileManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock

class SilenceZoneRepository(
    private val silenceZoneDao: SilenceZoneDao,
    private val trackingStateDao: ZoneTrackingStateDao,
    private val geofenceManager: GeofenceManager,
    private val soundProfileManager: SoundProfileManager
) {

    val manualZones: Flow<List<SilenceZone>> = silenceZoneDao.getManualZones()

    suspend fun getActiveZones(): List<SilenceZone> = silenceZoneDao.getActiveZones()
    suspend fun purgeAutoDetectedZones(): Int = silenceZoneDao.purgeAutoDetectedZones()

    suspend fun insertZone(zone: SilenceZone): Long {
        val id = silenceZoneDao.insert(zone.copy(id = 0L, currentlySilenced = false))
        if (zone.isActive) geofenceManager.addSilenceZoneGeofence(zone.copy(id = id))
        return id
    }

    /**
     * Saves edits. The zone is released first if it was holding the phone quiet, so a changed
     * location, radius or sound mode is re-evaluated from a clean state on the next fix.
     */
    suspend fun updateZone(zone: SilenceZone) = RealtimeLocationService.transitionMutex.withLock {
        val stored = silenceZoneDao.getZoneById(zone.id)
        if (stored?.currentlySilenced == true) soundProfileManager.releaseZoneAndRestore(zone.id)
        trackingStateDao.delete(zone.id)
        silenceZoneDao.update(zone.copy(currentlySilenced = false))
        if (zone.isActive) geofenceManager.addSilenceZoneGeofence(zone)
        else geofenceManager.removeSilenceZoneGeofence(zone.id)
    }

    suspend fun setActive(zone: SilenceZone, active: Boolean) = RealtimeLocationService.transitionMutex.withLock {
        silenceZoneDao.updateActiveStatus(zone.id, active)
        if (active) {
            geofenceManager.addSilenceZoneGeofence(zone.copy(isActive = true))
        } else {
            geofenceManager.removeSilenceZoneGeofence(zone.id)
            releaseIfHeld(zone.id)
            trackingStateDao.delete(zone.id)
        }
    }

    /** "Restore sound now" while still inside: lets go until the next time the zone is entered. */
    suspend fun manualCancelSilence(zone: SilenceZone) = RealtimeLocationService.transitionMutex.withLock {
        releaseIfHeld(zone.id)
    }

    suspend fun deleteZone(zone: SilenceZone) = RealtimeLocationService.transitionMutex.withLock {
        geofenceManager.removeSilenceZoneGeofence(zone.id)
        releaseIfHeld(zone.id)
        trackingStateDao.delete(zone.id)
        silenceZoneDao.delete(zone)
    }

    suspend fun syncGeofences() {
        silenceZoneDao.getActiveZones().forEach { geofenceManager.addSilenceZoneGeofence(it) }
    }

    private suspend fun releaseIfHeld(zoneId: Long) {
        val stored = silenceZoneDao.getZoneById(zoneId) ?: return
        if (stored.currentlySilenced || zoneId in soundProfileManager.heldZoneIds()) {
            soundProfileManager.releaseZoneAndRestore(zoneId)
            silenceZoneDao.updateSilenceState(zoneId, false, stored.priorRingerMode)
        }
    }
}
