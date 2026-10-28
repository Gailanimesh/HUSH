package com.silentzone.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.geofence.GeofenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles device boot completion to re-register all active silence zones and armed travel alarms.
 * Satisfies PRD §4.5 Reboot resilience.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        Log.d(TAG, "Device booted. Re-registering active SilentZone and TravelAlarm geofences.")

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SilentZoneDatabase.getDatabase(context)
                val geofenceManager = GeofenceManager(context)

                // 1. Re-register active silence zones
                val activeZones = db.silenceZoneDao().getActiveZones()
                for (zone in activeZones) {
                    geofenceManager.addSilenceZoneGeofence(zone)
                    Log.d(TAG, "Re-registered SilenceZone: ${zone.name}")
                }

                // 2. Re-register armed travel alarms
                val armedAlarms = db.travelAlarmDao().getArmedAlarms()
                for (alarm in armedAlarms) {
                    geofenceManager.addTravelAlarmGeofence(alarm)
                    Log.d(TAG, "Re-registered TravelAlarm: ${alarm.name}")
                }

                com.silentzone.location.WatchdogReceiver.scheduleHeartbeat(context)
                Log.d(TAG, "Boot geofence restoration completed: ${activeZones.size} zones, ${armedAlarms.size} alarms.")
            } catch (e: Exception) {
                Log.e(TAG, "Error re-registering geofences after boot", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
