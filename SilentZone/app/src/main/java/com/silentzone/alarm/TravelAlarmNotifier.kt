package com.silentzone.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.silentzone.R
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.MainActivity

/** Owns Hush's notification channels and every notification except the monitor's live status. */
class TravelAlarmNotifier(context: Context) {

    private val context = context.applicationContext
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val CHANNEL_SILENCE_ZONE = "channel_silence_zone"
        const val CHANNEL_TRAVEL_ALARM_ALERT = "channel_travel_alarm_alert_v3"
        const val CHANNEL_REALTIME_MONITOR = "channel_realtime_monitor"

        const val NOTIF_ID_SILENCE_STATUS = 1001
        const val NOTIF_ID_TRACKING_PAUSED = 1002
        const val NOTIF_ID_TRAVEL_ALARM = 2001
        const val NOTIF_ID_MISSED_ARRIVAL = 2002
        const val NOTIF_ID_REALTIME_MONITOR = 3001
        private const val TAG = "TravelAlarmNotifier"
    }

    init {
        createChannels()
    }

    private fun createChannels() {
        val quiet = NotificationChannel(
            CHANNEL_SILENCE_ZONE,
            context.getString(R.string.channel_silence_zone_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = context.getString(R.string.channel_silence_zone_desc) }

        // Sound and vibration come from AlarmVibrationService so the system never plays a second tone.
        val arrival = NotificationChannel(
            CHANNEL_TRAVEL_ALARM_ALERT,
            context.getString(R.string.channel_travel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_travel_alarm_desc)
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val monitor = NotificationChannel(
            CHANNEL_REALTIME_MONITOR,
            context.getString(R.string.channel_monitor_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_monitor_desc)
            setShowBadge(false)
        }

        manager.createNotificationChannels(listOf(quiet, arrival, monitor))
        runCatching {
            manager.deleteNotificationChannel("channel_travel_alarm_sound")
            manager.deleteNotificationChannel("channel_travel_alarm_vibrate")
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun showSilenceZoneNotification(zoneName: String, isSilenced: Boolean, targetMode: Int = ZoneSoundMode.VIBRATE) {
        val title = if (isSilenced) {
            context.getString(R.string.notif_quiet_title, zoneName)
        } else {
            context.getString(R.string.notif_restored_title)
        }
        val text = if (isSilenced) {
            context.getString(R.string.notif_quiet_text, ZoneSoundMode.getLabel(targetMode).lowercase())
        } else {
            context.getString(R.string.notif_restored_text, zoneName)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_SILENCE_ZONE)
            .setSmallIcon(R.drawable.ic_stat_hush)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(if (isSilenced) 0L else 60_000L)
            .build()
        post(NOTIF_ID_SILENCE_STATUS, notification)
    }

    /** Ongoing alarm notification; its full-screen intent shows the alert over the lock screen. */
    fun buildArrivalNotification(alarmId: Long, alarmName: String): Notification {
        val fullScreen = PendingIntent.getActivity(
            context, alarmId.toInt(),
            AlarmAlertActivity.intent(context, alarmId, alarmName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getBroadcast(
            context, alarmId.toInt(),
            Intent(context, TravelAlarmDismissReceiver::class.java)
                .putExtra(TravelAlarmDismissReceiver.EXTRA_ALARM_ID, alarmId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_TRAVEL_ALARM_ALERT)
            .setSmallIcon(R.drawable.ic_stat_hush)
            .setContentTitle(context.getString(R.string.notif_arrival_title, alarmName))
            .setContentText(context.getString(R.string.notif_arrival_text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(R.drawable.ic_stat_hush, context.getString(R.string.action_stop_alarm), stop)
            .build()
    }

    /** Used when the ringing service cannot start: still reaches the user, with the system's alarm treatment. */
    fun showArrivalFallback(alarmId: Long, alarmName: String) {
        post(NOTIF_ID_TRAVEL_ALARM, buildArrivalNotification(alarmId, alarmName))
    }

    fun showMissedArrival(alarmId: Long, alarmName: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_SILENCE_ZONE)
            .setSmallIcon(R.drawable.ic_stat_hush)
            .setContentTitle(context.getString(R.string.notif_missed_title, alarmName))
            .setContentText(context.getString(R.string.notif_missed_text))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        post(NOTIF_ID_MISSED_ARRIVAL + alarmId.toInt(), notification)
    }

    fun cancelTravelAlarmNotification() {
        manager.cancel(NOTIF_ID_TRAVEL_ALARM)
    }

    /** Places or trips are on, but Hush lost the location access it needs to watch them. */
    fun showTrackingPaused() {
        val text = context.getString(R.string.notif_paused_text)
        val notification = NotificationCompat.Builder(context, CHANNEL_SILENCE_ZONE)
            .setSmallIcon(R.drawable.ic_stat_hush)
            .setContentTitle(context.getString(R.string.notif_paused_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        post(NOTIF_ID_TRACKING_PAUSED, notification)
    }

    fun cancelTrackingPaused() {
        manager.cancel(NOTIF_ID_TRACKING_PAUSED)
    }

    private fun post(id: Int, notification: Notification) {
        val allowed = android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        try {
            manager.notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification blocked", e)
        }
    }
}
