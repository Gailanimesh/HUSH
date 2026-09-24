package com.silentzone.location

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.geofence.GeofenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Lightweight broadcast receiver to periodically ensure active silence zones and
 * travel alarms are registered with Google Play Services GeofencingClient.
 * Operates safely without exact alarms or prohibited background foreground service starts.
 */
class WatchdogReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WATCHDOG_HEARTBEAT = "com.silentzone.ACTION_WATCHDOG_HEARTBEAT"
        private const val WATCHDOG_INTERVAL_MS = 30 * 60 * 1000L // 30 minutes
        private const val REQUEST_CODE = 4001
        private const val TAG = "WatchdogReceiver"

        fun scheduleHeartbeat(context: Context) {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, WatchdogReceiver::class.java).apply {
                    action = ACTION_WATCHDOG_HEARTBEAT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val triggerAt = System.currentTimeMillis() + WATCHDOG_INTERVAL_MS
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
                Log.d(TAG, "Watchdog heartbeat scheduled safely (non-exact).")
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to schedule watchdog heartbeat safely: ${e.message}")
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        Log.d(TAG, "Watchdog receiver triggered (action=${intent?.action}): reconciling geofence state...")

        // Re-arm next standard heartbeat cycle
        scheduleHeartbeat(context)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SilentZoneDatabase.getDatabase(context)
                val activeZones = db.silenceZoneDao().getActiveZones()
                val armedAlarms = db.travelAlarmDao().getArmedAlarms()

                val geofenceManager = GeofenceManager(context)
                for (zone in activeZones) {
                    geofenceManager.addSilenceZoneGeofence(zone)
                }
                for (alarm in armedAlarms) {
                    geofenceManager.addTravelAlarmGeofence(alarm)
                }
                Log.d(TAG, "Watchdog geofence reconciliation complete (${activeZones.size} zones, ${armedAlarms.size} alarms).")
            } catch (e: Exception) {
                Log.e(TAG, "Error in WatchdogReceiver geofence reconciliation", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
