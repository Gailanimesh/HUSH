package com.silentzone.location

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Every 15 minutes, puts tracking back into a correct state (see [TrackingCoordinator]), which
 * restarts the live tracker if the phone stopped it.
 *
 * Android only lets a background app start a foreground service at certain moments. An exact
 * alarm is one of them, so the heartbeat is exact whenever the app may schedule exact alarms
 * (granted by default on Android 12–13). Otherwise it is inexact, which still works once Hush is
 * exempt from battery optimisation.
 */
class WatchdogReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_WATCHDOG_HEARTBEAT = "com.silentzone.ACTION_WATCHDOG_HEARTBEAT"
        private const val WATCHDOG_INTERVAL_MS = 15 * 60 * 1000L
        private const val REQUEST_CODE = 4001

        fun scheduleHeartbeat(context: Context) {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, WatchdogReceiver::class.java).apply { action = ACTION_WATCHDOG_HEARTBEAT }
                val pendingIntent = PendingIntent.getBroadcast(
                    context, REQUEST_CODE, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val triggerAt = System.currentTimeMillis() + WATCHDOG_INTERVAL_MS
                val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
                try {
                    if (exact) {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                    } else {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                    }
                } catch (revoked: SecurityException) {
                    // Exact alarms were revoked between the check and the call.
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
            } catch (error: Throwable) {
                Log.w("WatchdogReceiver", "Failed to schedule watchdog: " + error.message)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WATCHDOG_HEARTBEAT) return
        scheduleHeartbeat(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                TrackingCoordinator.reconcile(context, TrackingCoordinator.Reason.WATCHDOG)
            } catch (error: Exception) {
                Log.e("WatchdogReceiver", "Watchdog reconciliation failed", error)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
