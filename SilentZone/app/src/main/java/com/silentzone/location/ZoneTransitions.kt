package com.silentzone.location

import android.content.Context
import android.content.Intent
import android.location.Location
import android.util.Log
import androidx.core.content.ContextCompat
import com.silentzone.alarm.AlarmVibrationService
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.model.ZoneTrackingState
import com.silentzone.geofence.GeofenceManager
import com.silentzone.sound.SoundProfileManager

/**
 * The one place that changes zone / alarm state. The realtime service, the geofence receiver
 * and the recovery coordinator all call through here so they cannot disagree about what
 * "entered", "dwelling" or "left" means, and every change is persisted for process death.
 *
 * Callers must hold [RealtimeLocationService.transitionMutex].
 */
internal object ZoneTransitions {

    private const val TAG = "ZoneTransitions"

    /** A dwell timer older than its own length plus this grace is treated as abandoned. */
    private const val DWELL_STALE_GRACE_MS = 15 * 60_000L

    suspend fun silence(
        context: Context,
        db: SilentZoneDatabase,
        zone: SilenceZone,
        location: Location? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val sound = SoundProfileManager(context)
        val prior = sound.getCurrentRingerMode()
        if (!sound.captureAndApplyZone(zone.id, zone.targetMode)) {
            Log.w(TAG, "System refused to quiet the phone for zone ${zone.id}")
            return false
        }
        db.silenceZoneDao().updateSilenceState(zone.id, true, prior)
        db.zoneTrackingStateDao().upsert(state(zone.id, ZoneTrackingState.State.SILENCED, now, location))
        TravelAlarmNotifier(context).showSilenceZoneNotification(zone.name, isSilenced = true, targetMode = zone.targetMode)
        return true
    }

    suspend fun restore(
        context: Context,
        db: SilentZoneDatabase,
        zone: SilenceZone,
        location: Location? = null,
        now: Long = System.currentTimeMillis(),
        notify: Boolean = true
    ) {
        SoundProfileManager(context).releaseZoneAndRestore(zone.id)
        db.silenceZoneDao().updateSilenceState(zone.id, false, zone.priorRingerMode)
        db.zoneTrackingStateDao().upsert(state(zone.id, ZoneTrackingState.State.OUTSIDE, now, location))
        if (notify) {
            TravelAlarmNotifier(context).showSilenceZoneNotification(zone.name, isSilenced = false, targetMode = zone.targetMode)
        }
    }

    /**
     * Returns when the dwell period for [zone] ends, starting (and persisting) a timer if none is
     * running. An existing timer is reused so re-registered geofences, watchdog passes and process
     * restarts never push the deadline back.
     */
    suspend fun dwellDeadline(
        db: SilentZoneDatabase,
        zone: SilenceZone,
        now: Long = System.currentTimeMillis(),
        location: Location? = null
    ): Long {
        val dao = db.zoneTrackingStateDao()
        val existing = dao.get(zone.id)
        val dwellMs = zone.dwellMinutes.coerceAtLeast(0) * 60_000L
        val existingDeadline = existing?.dwellDeadlineEpochMs
        val lastSeen = existing?.lastVerifiedAtEpochMs ?: existing?.stateSinceEpochMs ?: 0L
        val reusable = existing?.state == ZoneTrackingState.State.DWELLING &&
            existingDeadline != null &&
            now - lastSeen <= dwellMs + DWELL_STALE_GRACE_MS

        if (reusable) {
            // Refresh the "still here" mark at most once a minute to keep writes cheap.
            if (now - lastSeen >= 60_000L) {
                dao.upsert(existing!!.copy(lastVerifiedAtEpochMs = now).withFix(location))
            }
            return existingDeadline!!
        }

        val deadline = now + dwellMs
        dao.upsert(
            state(zone.id, ZoneTrackingState.State.DWELLING, now, location)
                .copy(dwellDeadlineEpochMs = deadline)
        )
        return deadline
    }

    /** Clears an in-progress dwell timer when the device is confirmed outside. */
    suspend fun markOutside(
        db: SilentZoneDatabase,
        zoneId: Long,
        now: Long = System.currentTimeMillis(),
        location: Location? = null
    ) {
        val dao = db.zoneTrackingStateDao()
        val existing = dao.get(zoneId)
        if (existing == null || existing.state != ZoneTrackingState.State.OUTSIDE) {
            dao.upsert(state(zoneId, ZoneTrackingState.State.OUTSIDE, now, location))
        }
    }

    /**
     * Claims [alarm] exactly once across every caller, removes its geofence and starts the
     * ringing service. Returns true if this call fired the alarm.
     */
    suspend fun fireAlarm(context: Context, db: SilentZoneDatabase, alarm: TravelAlarm): Boolean {
        if (db.travelAlarmDao().claimTrigger(alarm.id) == 0) return false
        GeofenceManager(context).removeTravelAlarmGeofence(alarm.id)
        val intent = Intent(context, AlarmVibrationService::class.java).apply {
            action = AlarmVibrationService.ACTION_START_ALARM
            putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarm.id)
            putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarm.name)
            putExtra(AlarmVibrationService.EXTRA_VIBRATION_ONLY, alarm.vibrationOnly)
            putExtra(AlarmVibrationService.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            // Background start refused (rare: geofence and location-FGS callers are exempt).
            // A high-priority notification still reaches the user.
            Log.e(TAG, "Could not start alarm service; posting fallback alert", e)
            TravelAlarmNotifier(context).showArrivalFallback(alarm.id, alarm.name)
        }
        return true
    }

    fun distanceMeters(location: Location, latitude: Double, longitude: Double): Float {
        val result = FloatArray(1)
        Location.distanceBetween(location.latitude, location.longitude, latitude, longitude, result)
        return result[0]
    }

    private fun state(zoneId: Long, value: String, now: Long, location: Location?) =
        ZoneTrackingState(
            zoneId = zoneId,
            state = value,
            stateSinceEpochMs = now,
            lastVerifiedAtEpochMs = now
        ).withFix(location)

    private fun ZoneTrackingState.withFix(location: Location?): ZoneTrackingState =
        if (location == null) this else copy(
            lastLatitude = location.latitude,
            lastLongitude = location.longitude,
            lastAccuracyMeters = if (location.hasAccuracy()) location.accuracy else null
        )
}
