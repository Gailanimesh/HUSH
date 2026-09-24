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

class WatchdogReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_WATCHDOG_HEARTBEAT = "com.silentzone.ACTION_WATCHDOG_HEARTBEAT"
        private const val WATCHDOG_INTERVAL_MS = 30 * 60 * 1000L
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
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
