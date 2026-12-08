package com.silentzone.debug

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import com.silentzone.sound.SoundProfileManager

/**
 * Debug builds only. Drives the same calls Hush makes, so a phone's reaction can be read with
 * `settings get global mode_ringer` and `zen_mode`. Only the shell (DUMP permission) can send it:
 *
 *   adb shell am broadcast -n com.silentzone.debug/com.silentzone.debug.SoundProbeReceiver --es op ringer:0
 *
 * Ops: ringer:<mode>, adjust:<direction>[:flags], vol:<stream>:<index>[:flags], filter:<filter>, zone:<id>:<mode>, release:<id>, state.
 */
class SoundProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val audio = context.getSystemService(AudioManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        val op = intent.getStringExtra("op").orEmpty()
        val parts = op.split(':')
        val result = runCatching {
            when (parts[0]) {
                "ringer" -> audio.ringerMode = parts[1].toInt()
                "adjust" -> audio.adjustStreamVolume(AudioManager.STREAM_RING, parts[1].toInt(), parts.getOrNull(2)?.toInt() ?: 0)
                "vol" -> audio.setStreamVolume(parts[1].toInt(), parts[2].toInt(), parts.getOrNull(3)?.toInt() ?: 0)
                "filter" -> nm.setInterruptionFilter(parts[1].toInt())
                "zone" -> SoundProfileManager(context).captureAndApplyZone(parts[1].toLong(), parts[2].toInt())
                "release" -> SoundProfileManager(context).releaseZoneAndRestore(parts[1].toLong())
                else -> Unit
            }
        }
        Log.i(
            "SoundProbe",
            "op=$op result=$result ringer=${audio.ringerMode} filter=${nm.currentInterruptionFilter} " +
                "ringVol=${audio.getStreamVolume(AudioManager.STREAM_RING)} notifVol=${audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)} policy=${nm.isNotificationPolicyAccessGranted}"
        )
    }
}
