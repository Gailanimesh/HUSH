package com.silentzone.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.silentzone.ui.MainActivity

/**
 * Service to execute continuous pulsing vibration (and optional ringtone)
 * when a travel alarm triggers, waking the screen and presenting a clock-style alarm popup.
 */
class AlarmVibrationService : Service() {

    companion object {
        const val ACTION_START_ALARM = "com.silentzone.ACTION_START_ALARM"
        const val ACTION_STOP_ALARM = "com.silentzone.ACTION_STOP_ALARM"
        const val EXTRA_ALARM_NAME = "extra_alarm_name"
        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_VIBRATION_ONLY = "extra_vibration_only"
        const val EXTRA_RINGTONE_URI = "extra_ringtone_uri"
        const val NOTIFICATION_ID = 2001
        private const val TAG = "AlarmVibrationService"
    }

    private var vibrator: Vibrator? = null
    private var mediaPlayer: android.media.MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    @Volatile private var isAlarmActive = false
    private var activeAlarmId: Long = 0L

    override fun onCreate() {
        super.onCreate()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_ALARM -> {
                val alarmName = intent.getStringExtra(EXTRA_ALARM_NAME) ?: "Destination"
                val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
                val vibrationOnly = intent.getBooleanExtra(EXTRA_VIBRATION_ONLY, false)
                val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI)

                // Atomic guard against duplicate triggers from concurrent location updates or geofence
                if (isAlarmActive && activeAlarmId == alarmId) {
                    Log.d(TAG, "Alarm $alarmId is already actively alerting. Ignoring duplicate trigger.")
                    return START_NOT_STICKY
                }

                isAlarmActive = true
                activeAlarmId = alarmId

                acquireScreenWakeLock()
                startAlarmForeground(alarmId, alarmName)
                startVibration()

                if (!vibrationOnly) {
                    startAudioPlayback(ringtoneUri)
                } else {
                    stopAudioPlayback()
                    Log.d(TAG, "Vibration-only mode enabled: audio suppressed")
                }
            }
            ACTION_STOP_ALARM -> {
                stopAlarm()
            }
        }
        return START_NOT_STICKY
    }

    private fun acquireScreenWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            screenWakeLock = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "SilentZone:AlarmScreenWakeLock"
            )?.apply {
                acquire(20000L) // Keep screen lit for 20s
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not acquire screen wake lock", e)
        }
    }

    private fun startAlarmForeground(alarmId: Long, alarmName: String) {
        // Ensure notification channels are initialized
        TravelAlarmNotifier(this)

        // All alarm notifications use the dedicated silent alert channel.
        // Vibration and sound are managed exclusively by AlarmVibrationService so the OS never fires duplicate audio.
        val channelId = TravelAlarmNotifier.CHANNEL_TRAVEL_ALARM_ALERT

        // 1. Intent for opening the app normally
        val openIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 2. Full-Screen Alarm Activity Intent (wakes up screen and shows popup over lockscreen)
        val alertActivityIntent = Intent(this, AlarmAlertActivity::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_ALARM_NAME, alarmName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            alarmId.toInt(),
            alertActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 3. Notification action dismiss
        val dismissIntent = Intent(this, TravelAlarmDismissReceiver::class.java).apply {
            putExtra(TravelAlarmDismissReceiver.EXTRA_ALARM_ID, alarmId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            this,
            alarmId.toInt(),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Approaching $alarmName")
            .setContentText("You are entering your destination arrival perimeter.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle("Wake Alert • Approaching $alarmName")
                    .bigText("You have reached the alert zone for \"$alarmName\". Tap Dismiss below or press the volume/power buttons to silence.")
                    .setSummaryText("Transit Destination Alert")
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss Alarm", dismissPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        // Also launch AlarmAlertActivity directly to pop up immediately
        try {
            startActivity(alertActivityIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting AlarmAlertActivity directly", e)
        }
    }

    private fun startVibration() {
        val pattern = longArrayOf(0, 800, 400, 800, 400, 1200)
        val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = VibrationEffect.createWaveform(pattern, amplitudes, 0)
            vibrator?.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)
        }
    }

    private fun startAudioPlayback(customUriString: String? = null) {
        try {
            stopAudioPlayback()
            val customUri = customUriString?.let {
                try {
                    android.net.Uri.parse(it)
                } catch (e: Exception) {
                    null
                }
            }
            val alarmUri = customUri
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            mediaPlayer = android.media.MediaPlayer().apply {
                setDataSource(this@AlarmVibrationService, alarmUri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing alarm audio via MediaPlayer, falling back to Ringtone", e)
            try {
                val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(applicationContext, fallbackUri)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    play()
                }
            } catch (re: Exception) {
                Log.e(TAG, "Fallback ringtone failed", re)
            }
        }
    }

    private fun stopAudioPlayback() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.stop()
                }
                it.release()
            }
            mediaPlayer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing MediaPlayer", e)
        }
        try {
            ringtone?.stop()
            ringtone = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping Ringtone", e)
        }
    }

    private fun stopAlarm() {
        isAlarmActive = false
        activeAlarmId = 0L
        try {
            vibrator?.cancel()
            stopAudioPlayback()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping sound/vibrator", e)
        }

        try {
            if (screenWakeLock?.isHeld == true) {
                screenWakeLock?.release()
            }
        } catch (ignored: Exception) {}

        stopForeground(STOP_FOREGROUND_REMOVE)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        stopAlarm()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
