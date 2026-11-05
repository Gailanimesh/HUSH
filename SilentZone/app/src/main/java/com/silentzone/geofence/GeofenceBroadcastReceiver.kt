package com.silentzone.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.silentzone.data.db.SilentZoneDatabase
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
                RealtimeLocationService.transitionMutex.withLock {
                    // A live, precise stream already owns transitions; applying Play's slower
                    // view on top would only cause flapping.
                    if (RealtimeLocationService.isHealthy()) return@withLock
                    val db = SilentZoneDatabase.getDatabase(app)
                    for (fence in fences) {
                        val id = fence.requestId
                        when {
                            id.startsWith(PREFIX_ZONE) ->
                                id.removePrefix(PREFIX_ZONE).toLongOrNull()?.let { onZone(app, db, it, transition) }
                            id.startsWith(PREFIX_ALARM) ->
                                id.removePrefix(PREFIX_ALARM).toLongOrNull()?.let { onAlarm(app, db, it, transition) }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle geofence transition", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun onZone(context: Context, db: SilentZoneDatabase, zoneId: Long, transition: Int) {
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
            Geofence.GEOFENCE_TRANSITION_EXIT -> if (zone.currentlySilenced) {
                ZoneTransitions.restore(context, db, zone, now = now)
            } else {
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
