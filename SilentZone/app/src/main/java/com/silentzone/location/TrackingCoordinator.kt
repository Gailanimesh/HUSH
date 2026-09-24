package com.silentzone.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import com.silentzone.sound.SoundProfileManager
import com.silentzone.alarm.AlarmVibrationService
import androidx.core.content.ContextCompat
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.geofence.GeofenceManager
import com.silentzone.data.model.ZoneTrackingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Single source of truth for background tracking recovery.
 *
 * Silent Zones are primarily maintained by Android geofencing.
 * RealtimeLocationService is reserved for armed Travel Alarms.
 */
object TrackingCoordinator {

    enum class Reason {
        APP_START,
        BOOT,
        PACKAGE_REPLACED,
        WATCHDOG,
        PERMISSION_CHANGED,
        LOCATION_SETTINGS_CHANGED
    }

    suspend fun reconcile(context: Context, reason: Reason) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val db = SilentZoneDatabase.getDatabase(appContext)
        val geofenceManager = GeofenceManager(appContext)

        if (!hasBackgroundLocation(appContext)) {
            return@withContext
        }

        val activeZones = db.silenceZoneDao().getActiveZones()
        val armedAlarms = db.travelAlarmDao().getArmedAlarms()

        // Request IDs make registration idempotent, so this is safe after any
        // reboot, process death, app update, or watchdog wakeup.
        activeZones.forEach { geofenceManager.addSilenceZoneGeofence(it) }
        armedAlarms.forEach { geofenceManager.addTravelAlarmGeofence(it) }

        // Recovery pass: if the process died while already inside a zone, Android
        // may not deliver another ENTER event. Reconcile the persisted state once.
        val location = LocationHelper(appContext).getFreshHighAccuracyLocation(4000L)
        if (location != null && (!location.hasAccuracy() || location.accuracy <= 100f)) {
            reconcileZonesAtLocation(appContext, db, activeZones, location)
            reconcileArmedAlarmsAtLocation(appContext, db, geofenceManager, armedAlarms, location)
        }

        LocationMonitorController.syncMonitoringState(
            appContext,
            activeZonesCount = activeZones.size,
            armedAlarmsCount = armedAlarms.size,
            enabledRulesCount = 0
        )
    }


    private suspend fun reconcileZonesAtLocation(
        context: Context,
        db: SilentZoneDatabase,
        zones: List<com.silentzone.data.model.SilenceZone>,
        location: Location
    ) {
        val soundManager = SoundProfileManager(context)
        val stateDao = db.zoneTrackingStateDao()
        val now = System.currentTimeMillis()

        for (zone in zones) {
            val result = FloatArray(1)
            Location.distanceBetween(
                location.latitude, location.longitude,
                zone.latitude, zone.longitude,
                result
            )
            val radius = zone.radius.coerceAtLeast(GeofenceManager.MIN_ZONE_RADIUS_METERS)
            val inside = result[0] <= radius

            if (inside) {
                if (!zone.currentlySilenced && zone.dwellMinutes <= 0) {
                    val prior = soundManager.getCurrentRingerMode()
                    if (soundManager.captureAndApplyZone(zone.id, zone.targetMode)) {
                        db.silenceZoneDao().updateSilenceState(zone.id, true, prior)
                        stateDao.upsert(
                            ZoneTrackingState(
                                zoneId = zone.id,
                                state = ZoneTrackingState.State.SILENCED,
                                stateSinceEpochMs = now,
                                lastVerifiedAtEpochMs = now,
                                lastLatitude = location.latitude,
                                lastLongitude = location.longitude,
                                lastAccuracyMeters = location.accuracy
                            )
                        )
                    }
                } else if (!zone.currentlySilenced && zone.dwellMinutes > 0) {
                    val existing = stateDao.get(zone.id)
                    val deadline = existing?.dwellDeadlineEpochMs
                        ?: (now + zone.dwellMinutes * 60_000L)
                    stateDao.upsert(
                        ZoneTrackingState(
                            zoneId = zone.id,
                            state = if (now >= deadline) ZoneTrackingState.State.SILENCED else ZoneTrackingState.State.DWELLING,
                            stateSinceEpochMs = existing?.stateSinceEpochMs ?: now,
                            dwellDeadlineEpochMs = deadline,
                            lastVerifiedAtEpochMs = now,
                            lastLatitude = location.latitude,
                            lastLongitude = location.longitude,
                            lastAccuracyMeters = location.accuracy
                        )
                    )
                    if (now >= deadline) {
                        val prior = soundManager.getCurrentRingerMode()
                        if (soundManager.captureAndApplyZone(zone.id, zone.targetMode)) {
                            db.silenceZoneDao().updateSilenceState(zone.id, true, prior)
                        }
                    }
                } else {
                    stateDao.upsert(
                        ZoneTrackingState(
                            zoneId = zone.id,
                            state = ZoneTrackingState.State.SILENCED,
                            stateSinceEpochMs = now,
                            lastVerifiedAtEpochMs = now,
                            lastLatitude = location.latitude,
                            lastLongitude = location.longitude,
                            lastAccuracyMeters = location.accuracy
                        )
                    )
                }
            } else if (zone.currentlySilenced) {
                val otherInside = zones.any { other ->
                    other.id != zone.id && other.currentlySilenced &&
                        distanceMeters(location, other.latitude, other.longitude) <=
                        other.radius.coerceAtLeast(GeofenceManager.MIN_ZONE_RADIUS_METERS)
                }
                soundManager.releaseZoneAndRestore(zone.id, forceFullRestore = !otherInside)
                db.silenceZoneDao().updateSilenceState(zone.id, false, zone.priorRingerMode)
                stateDao.upsert(
                    ZoneTrackingState(
                        zoneId = zone.id,
                        state = ZoneTrackingState.State.OUTSIDE,
                        stateSinceEpochMs = now,
                        lastVerifiedAtEpochMs = now,
                        lastLatitude = location.latitude,
                        lastLongitude = location.longitude,
                        lastAccuracyMeters = location.accuracy
                    )
                )
            }
        }
        stateDao.deleteOrphans()
    }

    private suspend fun reconcileArmedAlarmsAtLocation(
        context: Context,
        db: SilentZoneDatabase,
        geofenceManager: GeofenceManager,
        alarms: List<com.silentzone.data.model.TravelAlarm>,
        location: Location
    ) {
        for (alarm in alarms) {
            if (!alarm.isArmed || alarm.hasTriggeredThisTrip) continue
            if (distanceMeters(location, alarm.latitude, alarm.longitude) <= alarm.radius) {
                db.travelAlarmDao().updateTriggeredStatus(alarm.id, true, false)
                geofenceManager.removeTravelAlarmGeofence(alarm.id)
                val intent = android.content.Intent(context, AlarmVibrationService::class.java).apply {
                    action = AlarmVibrationService.ACTION_START_ALARM
                    putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarm.id)
                    putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarm.name)
                    putExtra(AlarmVibrationService.EXTRA_VIBRATION_ONLY, alarm.vibrationOnly)
                    putExtra(AlarmVibrationService.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }

    private fun distanceMeters(location: Location, latitude: Double, longitude: Double): Float {
        val result = FloatArray(1)
        Location.distanceBetween(location.latitude, location.longitude, latitude, longitude, result)
        return result[0]
    }

 
    private suspend fun reconcileZonesAtLocation(
        context: Context,
        db: SilentZoneDatabase,
        zones: List<com.silentzone.data.model.SilenceZone>,
        location: Location
    ) {
        val soundManager = SoundProfileManager(context)
        val stateDao = db.zoneTrackingStateDao()
        val now = System.currentTimeMillis()

        for (zone in zones) {
            val distance = distanceMeters(location, zone.latitude, zone.longitude)
            val radius = zone.radius.coerceAtLeast(GeofenceManager.MIN_ZONE_RADIUS_METERS)
            val inside = distance <= radius

            if (inside && !zone.currentlySilenced) {
                if (zone.dwellMinutes <= 0) {
                    val prior = soundManager.getCurrentRingerMode()
                    if (soundManager.captureAndApplyZone(zone.id, zone.targetMode)) {
                        db.silenceZoneDao().updateSilenceState(zone.id, true, prior)
                        stateDao.upsert(ZoneTrackingState(zone.id, ZoneTrackingState.State.SILENCED, now, null, now, location.latitude, location.longitude, location.accuracy))
                    }
                } else {
                    val existing = stateDao.get(zone.id)
                    val deadline = existing?.dwellDeadlineEpochMs ?: (now + zone.dwellMinutes * 60_000L)
                    if (now >= deadline) {
                        val prior = soundManager.getCurrentRingerMode()
                        if (soundManager.captureAndApplyZone(zone.id, zone.targetMode)) {
                            db.silenceZoneDao().updateSilenceState(zone.id, true, prior)
                            stateDao.upsert(ZoneTrackingState(zone.id, ZoneTrackingState.State.SILENCED, existing?.stateSinceEpochMs ?: now, deadline, now, location.latitude, location.longitude, location.accuracy))
                        }
                    } else {
                        stateDao.upsert(ZoneTrackingState(zone.id, ZoneTrackingState.State.DWELLING, existing?.stateSinceEpochMs ?: now, deadline, now, location.latitude, location.longitude, location.accuracy))
                    }
                }
            } else if (!inside && zone.currentlySilenced) {
                val otherInside = zones.any { other ->
                    other.id != zone.id && other.currentlySilenced &&
                        distanceMeters(location, other.latitude, other.longitude) <=
                        other.radius.coerceAtLeast(GeofenceManager.MIN_ZONE_RADIUS_METERS)
                }
                soundManager.releaseZoneAndRestore(zone.id, forceFullRestore = !otherInside)
                db.silenceZoneDao().updateSilenceState(zone.id, false, zone.priorRingerMode)
                stateDao.upsert(ZoneTrackingState(zone.id, ZoneTrackingState.State.OUTSIDE, now, null, now, location.latitude, location.longitude, location.accuracy))
            }
        }
        stateDao.deleteOrphans()
    }

    private suspend fun reconcileArmedAlarmsAtLocation(
        context: Context,
        db: SilentZoneDatabase,
        geofenceManager: GeofenceManager,
        alarms: List<com.silentzone.data.model.TravelAlarm>,
        location: Location
    ) {
        for (alarm in alarms) {
            if (!alarm.isArmed || alarm.hasTriggeredThisTrip) continue
            if (distanceMeters(location, alarm.latitude, alarm.longitude) > alarm.radius) continue

            db.travelAlarmDao().updateTriggeredStatus(alarm.id, true, false)
            geofenceManager.removeTravelAlarmGeofence(alarm.id)

            val serviceIntent = android.content.Intent(context, AlarmVibrationService::class.java).apply {
                action = AlarmVibrationService.ACTION_START_ALARM
                putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarm.name)
                putExtra(AlarmVibrationService.EXTRA_VIBRATION_ONLY, alarm.vibrationOnly)
                putExtra(AlarmVibrationService.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }
    }

    private fun distanceMeters(location: Location, latitude: Double, longitude: Double): Float {
        val result = FloatArray(1)
        Location.distanceBetween(location.latitude, location.longitude, latitude, longitude, result)
        return result[0]
    }

    private fun hasBackgroundLocation(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val background = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return (fine || coarse) && background
    }
}
