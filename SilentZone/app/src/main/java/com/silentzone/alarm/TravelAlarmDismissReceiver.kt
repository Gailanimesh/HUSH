package com.silentzone.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** "Stop" action on the arrival notification. Not exported: only our own PendingIntent reaches it. */
class TravelAlarmDismissReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_ALARM_ID = "extra_alarm_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        // stopService (not a STOP start command) needs no foreground-start allowance.
        context.stopService(Intent(context, AlarmVibrationService::class.java))
        context.sendBroadcast(Intent(AlarmAlertActivity.ACTION_DISMISS_ALARM).setPackage(context.packageName))
        TravelAlarmNotifier(context).cancelTravelAlarmNotification()
    }
}
