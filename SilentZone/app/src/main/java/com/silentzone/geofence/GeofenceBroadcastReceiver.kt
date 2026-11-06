package com.silentzone.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.location.LocationMonitorController
import com.silentzone.location.RealtimeLocationService
import com.silentzone.location.ZoneTransitions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Play Services geofence callbacks: the low-power backstop for when the realtime service is
 * stopped, throttled or between precise fixes.
 *  - Zones: ENTER (immediate zones) or DWELL (timed zones) quiets the phone; EXIT restores it.
 *  - Alarms: ENTER fires once per trip.
 */
class GeofenceBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GeofenceReceiver"
        internal const val PREFIX_ZONE = "zone_"
        internal const val PREFIX_ALARM = "alarm_"
        /** The leash geofence around the user (see [GeofenceManager.setLeash]). */
        internal const val LEASH_ID = "leash"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.e(TAG, "Geofence error: ${GeofenceStatusCodes.getStatusCodeString(event.errorCode)}")
            return
        }
        val transition = event.geofenceTransition
        val fences = event.triggeringGeofences ?: return
        val app = context.applicationContext

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SilentZoneDatabase.getDatabase(app)
                // A live tracker (perhaps resting or on coarse fixes) is asked to confirm exits
                // from quiet places itself rather than trusting Play's often-false indoor exits.
                val trackerAlive = RealtimeLocationService.isRunningHere()
                RealtimeLocationService.transitionMutex.withLock {
                    // A live, precise stream already owns transitions; applying Play's slower
                    // view on top would only cause flapping.
                    if (RealtimeLocationService.isHealthy()) return@withLock
                    for (fence in fences) {
                        val id = fence.requestId
                        when {
                            id.startsWith(PREFIX_ZONE) ->
                                id.removePrefix(PREFIX_ZONE).toLongOrNull()?.let { onZone(app, db, it, transition, trackerAlive) }
                            id.startsWith(PREFIX_ALARM) ->
                                id.removePrefix(PREFIX_ALARM).toLongOrNull()?.let { onAlarm(app, db, it, transition) }
                        }
                    }
                }
                if (!trackerAlive && fences.any { it.requestId == LEASH_ID }) {
                    // Redraw the leash where the user is now, so the next move wakes us again even
                    // if the tracker below cannot start. (A live tracker moves it itself.)
                    event.triggeringLocation?.let { GeofenceManager(app).setLeash(it.latitude, it.longitude) }
                }
                // A geofence event is one of the few moments Android lets an app start a
                // foreground service from the background: use it to bring the tracker back.
                LocationMonitorController.syncMonitoringState(
                    app,
                    activeZonesCount = db.silenceZoneDao().getActiveZones().size,
                    armedAlarmsCount = db.travelAlarmDao().getArmedAlarms().size
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle geofence transition", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun onZone(context: Context, db: SilentZoneDatabase, zoneId: Long, transition: Int, trackerAlive: Boolean) {
        val zone = db.silenceZoneDao().getZoneById(zoneId) ?: return
        if (!zone.isActive) return
        val now = System.currentTimeMillis()
        when (transition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> if (!zone.currentlySilenced) {
                if (zone.dwellMinutes <= 0) {
                    ZoneTransitions.silence(context, db, zone, now = now)
                } else if (now >= ZoneTransitions.dwellDeadline(db, zone, now)) {
                    // A dwell timer started earlier (e.g. before a reboot) has already run out.
                    ZoneTransitions.silence(context, db, zone, now = now)
                }
            }
            // Play Services only sends DWELL after the zone's loitering delay has elapsed.
            Geofence.GEOFENCE_TRANSITION_DWELL -> if (!zone.currentlySilenced) {
                ZoneTransitions.silence(context, db, zone, now = now)
            }
            // Play's EXIT is often wrong indoors. A live tracker switches to GPS and confirms the
            // exit itself (two fixes outside), so a cinema doesn't start ringing on a false alarm;
            // it falls back to Play if no precise fix comes. Without a tracker, Play is all we have.
            Geofence.GEOFENCE_TRANSITION_EXIT -> if (zone.currentlySilenced) {
                if (!RealtimeLocationService.confirmGeofenceExit(zone.id)) {
                    ZoneTransitions.restore(context, db, zone, now = now)
                }
            } else if (!trackerAlive) {
                // A live tracker keeps dwell timers itself; a false exit must not restart them.
                ZoneTransitions.markOutside(db, zone.id, now)
            }
        }
    }

    private suspend fun onAlarm(context: Context, db: SilentZoneDatabase, alarmId: Long, transition: Int) {
        if (transition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        val alarm = db.travelAlarmDao().getAlarmById(alarmId) ?: return
        if (alarm.isArmed && !alarm.hasTriggeredThisTrip) {
            ZoneTransitions.fireAlarm(context, db, alarm)
        }
    }
}
