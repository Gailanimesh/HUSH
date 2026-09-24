package com.silentzone.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.silentzone.R
import com.silentzone.ui.MainActivity

class TravelAlarmNotifier(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val CHANNEL_SILENCE_ZONE = "channel_silence_zone"
        const val CHANNEL_TRAVEL_ALARM_ALERT = "channel_travel_alarm_alert_v3"
        const val CHANNEL_TRAVEL_ALARM_SOUND = "channel_travel_alarm_alert_v3" // alias for backward compatibility
        const val CHANNEL_TRAVEL_ALARM_VIBRATE = "channel_travel_alarm_alert_v3" // alias for backward compatibility
        const val CHANNEL_TRAVEL_ALARM = "channel_travel_alarm_alert_v3" // alias for backward compatibility
        const val CHANNEL_REALTIME_MONITOR = "channel_realtime_monitor"

        const val NOTIF_ID_SILENCE_STATUS = 1001
        const val NOTIF_ID_TRAVEL_ALARM = 2001
        const val NOTIF_ID_REALTIME_MONITOR = 3001
    }

    init {
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val silenceChannel = NotificationChannel(
                CHANNEL_SILENCE_ZONE,
                context.getString(R.string.channel_silence_zone_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_silence_zone_desc)
            }

            // Transit Arrival Alarm Channel (Sound & Vibration are managed with full hardware looping by AlarmVibrationService)
            // Channel sound and vibration are explicitly disabled to prevent Android OS from firing a duplicate clashing tone.
            val alarmAlertChannel = NotificationChannel(
                CHANNEL_TRAVEL_ALARM_ALERT,
                "Transit Arrival Alert",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen destination arrival alerts"
                setSound(null, null)
                enableVibration(false)
            }

            val monitorChannel = NotificationChannel(
                CHANNEL_REALTIME_MONITOR,
                context.getString(R.string.channel_monitor_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_monitor_desc)
                setShowBadge(false)
            }

            notificationManager.createNotificationChannel(silenceChannel)
            notificationManager.createNotificationChannel(alarmAlertChannel)
            notificationManager.createNotificationChannel(monitorChannel)

            // Delete obsolete channels to purge conflicting sound settings on existing devices
            try {
                notificationManager.deleteNotificationChannel("channel_travel_alarm_sound")
                notificationManager.deleteNotificationChannel("channel_travel_alarm_vibrate")
            } catch (ignored: Exception) {}
        }
    }

    fun showSilenceZoneNotification(zoneName: String, isSilenced: Boolean, targetMode: Int = com.silentzone.sound.ZoneSoundMode.VIBRATE) {
        val openIntent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val modeLabel = when (targetMode) {
            com.silentzone.sound.ZoneSoundMode.DO_NOT_DISTURB -> "Do Not Disturb"
            com.silentzone.sound.ZoneSoundMode.SILENT -> "Silent"
            else -> "Vibrate"
        }
        val title = if (isSilenced) "SilentZone Active ($modeLabel)" else "SilentZone Restored"
        val message = if (isSilenced) {
            "Active in \"$zoneName\". Sound profile set to $modeLabel."
        } else {
            "Exited \"$zoneName\". Prior ringer mode restored."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_SILENCE_ZONE)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(message)
                    .setSummaryText("Hush Ambient Control")
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificationManager.notify(NOTIF_ID_SILENCE_STATUS, notification)
    }

    fun cancelTravelAlarmNotification() {
        notificationManager.cancel(NOTIF_ID_TRAVEL_ALARM)
        notificationManager.cancel(AlarmVibrationService.NOTIFICATION_ID)
    }
}
