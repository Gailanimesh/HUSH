package com.silentzone.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Receiver invoked when the user clicks the "Dismiss Alarm" action button
 * on the Travel Alarm notification.
 */
class TravelAlarmDismissReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_ALARM_ID = "extra_alarm_id"
        private const val TAG = "AlarmDismissReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        Log.d(TAG, "Dismiss Alarm triggered from notification action.")

        // 1. Immediately stop AlarmVibrationService (stops ringtone, vibrator, wakelock, and foreground state)
        try {
            context.stopService(Intent(context, AlarmVibrationService::class.java))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop AlarmVibrationService", e)
        }

        // 2. Close full-screen AlarmAlertActivity if displayed
        try {
            val dismissActivityIntent = Intent(AlarmAlertActivity.ACTION_DISMISS_ALARM).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(dismissActivityIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to broadcast dismiss to activity", e)
        }

        // 3. Explicitly cancel all travel alarm notifications
        try {
            val notifier = TravelAlarmNotifier(context)
            notifier.cancelTravelAlarmNotification()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cancel notification", e)
        }
    }
}
