package com.silentzone.alarm

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.silentzone.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Rings and vibrates for an arrival alarm until the user stops it, or for [AUTO_STOP_MS] at most.
 * Sound and vibration both use alarm usage, so they play through Silent mode, Do Not Disturb
 * (alarms are allowed by default) and Battery Saver.
 */
class AlarmVibrationService : Service() {

    companion object {
        const val ACTION_START_ALARM = "com.silentzone.ACTION_START_ALARM"
        const val ACTION_STOP_ALARM = "com.silentzone.ACTION_STOP_ALARM"
        const val EXTRA_ALARM_NAME = "extra_alarm_name"
        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_VIBRATION_ONLY = "extra_vibration_only"
        const val EXTRA_RINGTONE_URI = "extra_ringtone_uri"
        const val NOTIFICATION_ID = TravelAlarmNotifier.NOTIF_ID_TRAVEL_ALARM
        private const val TAG = "AlarmVibrationService"
        private const val AUTO_STOP_MS = 10 * 60_000L

        private val _ringing = MutableStateFlow<Long?>(null)
        /** Id of the alarm currently ringing, or null. */
        val ringing: StateFlow<Long?> = _ringing.asStateFlow()

        fun stopIntent(context: Context) =
            Intent(context, AlarmVibrationService::class.java).setAction(ACTION_STOP_ALARM)
    }

    private val alarmAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { onTimedOut() }

    private var vibrator: Vibrator? = null
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeAlarmId: Long? = null
    private var activeAlarmName: String = ""

    override fun onCreate() {
        super.onCreate()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val alarmId = intent?.getLongExtra(EXTRA_ALARM_ID, 0L) ?: 0L
        val alarmName = intent?.getStringExtra(EXTRA_ALARM_NAME) ?: activeAlarmName.ifBlank { getString(R.string.alarm_default_destination) }

        // Whatever the action, startForegroundService() obliges us to call startForeground().
        if (!enterForeground(alarmId.takeIf { it != 0L } ?: activeAlarmId ?: 0L, alarmName)) {
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_START_ALARM -> {
                if (activeAlarmId == alarmId) return START_NOT_STICKY // duplicate trigger
                stopOutputs()
                activeAlarmId = alarmId
                activeAlarmName = alarmName
                _ringing.value = alarmId
                acquireWakeLock()
                startVibration()
                if (!intent.getBooleanExtra(EXTRA_VIBRATION_ONLY, false)) {
                    startSound(intent.getStringExtra(EXTRA_RINGTONE_URI))
                }
                handler.removeCallbacks(autoStop)
                handler.postDelayed(autoStop, AUTO_STOP_MS)
                launchAlertScreen(alarmId, alarmName)
            }
            else -> stopAlarm()
        }
        return START_NOT_STICKY
    }

    private fun enterForeground(alarmId: Long, alarmName: String): Boolean = try {
        val notification = TravelAlarmNotifier(this).buildArrivalNotification(alarmId, alarmName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else 0
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (e: Exception) {
        Log.e(TAG, "Could not enter foreground; posting the alert as a notification", e)
        TravelAlarmNotifier(this).showArrivalFallback(alarmId, alarmName)
        stopSelf()
        false
    }

    /** Best effort: works while Hush is visible; otherwise the full-screen intent takes over. */
    private fun launchAlertScreen(alarmId: Long, alarmName: String) {
        try {
            startActivity(AlarmAlertActivity.intent(this, alarmId, alarmName))
        } catch (e: Exception) {
            Log.d(TAG, "Direct alert launch not allowed; relying on full-screen notification")
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION") // Needed so the screen lights up on devices that ignore turnScreenOn.
            wakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "Hush:ArrivalAlarm"
            ).apply { acquire(30_000L) }
        } catch (e: Exception) {
            Log.w(TAG, "Wake lock unavailable", e)
        }
    }

    private fun startVibration() {
        val vib = vibrator ?: return
        val effect = VibrationEffect.createWaveform(
            longArrayOf(0, 700, 350, 700, 350, 1100, 900),
            intArrayOf(0, 255, 0, 255, 0, 255, 0),
            0
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vib.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(effect, alarmAttributes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration failed", e)
        }
    }

    private fun startSound(customUri: String?) {
        val chosen = customUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val fallback = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        for (uri in listOfNotNull(chosen, fallback).distinct()) {
            if (playWithMediaPlayer(uri)) return
        }
        // Last resort: the system ringtone player can read URIs our process cannot.
        val uri = chosen ?: fallback ?: return
        try {
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                audioAttributes = alarmAttributes
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
        } catch (e: Exception) {
            Log.e(TAG, "No playable alarm sound; vibration only", e)
        }
    }

    private fun playWithMediaPlayer(uri: Uri): Boolean {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(alarmAttributes)
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
            true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot play $uri", e)
            mp.release()
            false
        }
    }

    private fun stopOutputs() {
        handler.removeCallbacks(autoStop)
        runCatching { vibrator?.cancel() }
        player?.let { mp -> runCatching { if (mp.isPlaying) mp.stop() }; mp.release() }
        player = null
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun onTimedOut() {
        val name = activeAlarmName
        val id = activeAlarmId
        stopAlarm()
        if (id != null) TravelAlarmNotifier(this).showMissedArrival(id, name)
    }

    private fun stopAlarm() {
        stopOutputs()
        activeAlarmId = null
        _ringing.value = null
        sendBroadcast(Intent(AlarmAlertActivity.ACTION_DISMISS_ALARM).setPackage(packageName))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        stopOutputs()
        _ringing.value = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
