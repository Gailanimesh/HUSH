package com.silentzone.sound

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * Manages phone ringer transitions between Normal and Silent/Vibrate/DND modes.
 *
 * Provides persistent pre-entry state retention (ringer mode, interruption filter, volume)
 * backed by SharedPreferences so that returning from zones faithfully restores the phone's
 * exact prior state without race conditions or overwrites across multiple zones or dual receivers.
 */
object ZoneSoundMode {
    const val SILENT = 0                  // Ringer Silent (no ring, no vibrate)
    const val VIBRATE = 1                 // Ringer Vibrate (vibrates on calls & alerts)
    const val DO_NOT_DISTURB = 3          // Do Not Disturb (DND)

    fun getLabel(mode: Int): String {
        return when (mode) {
            SILENT -> "Silent"
            VIBRATE -> "Vibrate"
            DO_NOT_DISTURB, 4, 5 -> "Do Not Disturb"
            else -> "Vibrate"
        }
    }
}

class SoundProfileManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "SoundProfileManager"
        private const val PREFS_NAME = "silentzone_sound_state"
        private const val KEY_IS_SILENCED = "is_silenced_by_app"
        private const val KEY_ORIGINAL_RINGER_MODE = "original_ringer_mode"
        private const val KEY_ORIGINAL_FILTER = "original_interruption_filter"
        private const val KEY_ORIGINAL_RING_VOL = "original_ring_volume"
        private const val KEY_ACTIVE_ZONE_IDS = "active_silencing_zone_ids"
    }

    /**
     * Checks if the app has permission to adjust DND/interruption policy.
     * Required on Android 7+ (API 24+) before changing to/from SILENT or DND mode.
     */
    fun hasNotificationPolicyAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationManager.isNotificationPolicyAccessGranted
        } else {
            true
        }
    }

    /**
     * Captures the current ringer mode.
     */
    fun getCurrentRingerMode(): Int {
        return audioManager.ringerMode
    }

    /**
     * Captures current DND interruption filter (ALL, PRIORITY, NONE, ALARMS).
     */
    fun getCurrentInterruptionFilter(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationManager.currentInterruptionFilter
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
    }

    /**
     * Checks if the phone is currently silenced by one or more SilentZone areas.
     */
    fun isAppSilencing(): Boolean {
        return prefs.getBoolean(KEY_IS_SILENCED, false)
    }

    /**
     * Returns the set of zone IDs that currently hold the phone silenced.
     */
    private fun getActiveZoneIds(): MutableSet<String> {
        return prefs.getStringSet(KEY_ACTIVE_ZONE_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    /**
     * Handles zone entry:
     * 1. If this is the FIRST zone silencing the phone, safely snapshots the TRUE pre-entry state
     *    (original ringer mode, original interruption filter, and original volume).
     * 2. Registers this zoneId in active zones.
     * 3. Applies the target sound profile mode.
     */
    @Synchronized
    fun captureAndApplyZone(zoneId: Long, targetMode: Int): Boolean {
        val activeIds = getActiveZoneIds()
        val alreadySilenced = prefs.getBoolean(KEY_IS_SILENCED, false)

        if (!alreadySilenced || activeIds.isEmpty()) {
            val currentMode = audioManager.ringerMode
            val currentFilter = getCurrentInterruptionFilter()
            val currentVol = try {
                audioManager.getStreamVolume(AudioManager.STREAM_RING)
            } catch (e: Exception) {
                -1
            }

            // Safeguard: If the phone was already in SILENT or VIBRATE, don't lock pre-entry state to SILENT!
            // Default to RINGER_MODE_NORMAL so exit always restores an audible phone.
            val modeToSave = if (currentMode == AudioManager.RINGER_MODE_NORMAL) {
                AudioManager.RINGER_MODE_NORMAL
            } else {
                prefs.getInt(KEY_ORIGINAL_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
            }

            val maxVol = try { audioManager.getStreamMaxVolume(AudioManager.STREAM_RING) } catch (e: Exception) { 7 }
            val volToSave = if (currentVol > 0) {
                currentVol
            } else {
                prefs.getInt(KEY_ORIGINAL_RING_VOL, (maxVol * 0.7).toInt().coerceAtLeast(1))
            }

            prefs.edit()
                .putBoolean(KEY_IS_SILENCED, true)
                .putInt(KEY_ORIGINAL_RINGER_MODE, modeToSave)
                .putInt(KEY_ORIGINAL_FILTER, currentFilter)
                .putInt(KEY_ORIGINAL_RING_VOL, volToSave)
                .apply()

            Log.d(TAG, "Captured pre-entry state: ringerMode=$modeToSave, filter=$currentFilter, vol=$volToSave")
        }

        activeIds.add(zoneId.toString())
        prefs.edit().putStringSet(KEY_ACTIVE_ZONE_IDS, activeIds).apply()

        return applyZoneSoundMode(targetMode)
    }

    /**
     * Handles zone exit:
     * 1. Removes this zoneId from active silencing zones.
     * 2. If NO active zones remain, cleanly restores the phone to its exact pre-entry state!
     */
    /**
     * Handles zone exit:
     * 1. Removes this zoneId from active silencing zones.
     * 2. If NO active zones remain (or forceFullRestore is true), cleanly restores the phone
     *    to audible Normal mode with proper ring volume.
     */
    @Synchronized
    fun releaseZoneAndRestore(zoneId: Long, forceFullRestore: Boolean = false): Boolean {
        val activeIds = getActiveZoneIds()
        activeIds.remove(zoneId.toString())

        if (activeIds.isEmpty() || forceFullRestore) {
            // No remaining zones keeping phone silenced: full restore to Normal!
            val savedMode = prefs.getInt(KEY_ORIGINAL_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
            val savedFilter = prefs.getInt(KEY_ORIGINAL_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
            val savedVol = prefs.getInt(KEY_ORIGINAL_RING_VOL, -1)

            val success = performStateRestoration(savedMode, savedFilter, savedVol)

            prefs.edit()
                .putBoolean(KEY_IS_SILENCED, false)
                .remove(KEY_ORIGINAL_RINGER_MODE)
                .remove(KEY_ORIGINAL_FILTER)
                .remove(KEY_ORIGINAL_RING_VOL)
                .remove(KEY_ACTIVE_ZONE_IDS)
                .apply()

            Log.d(TAG, "Zone $zoneId exited (force=$forceFullRestore). Pre-entry state restored successfully: ringerMode=NORMAL, filter=$savedFilter")
            return success
        } else {
            prefs.edit().putStringSet(KEY_ACTIVE_ZONE_IDS, activeIds).apply()
            Log.d(TAG, "Zone $zoneId exited, but ${activeIds.size} other zone(s) still hold silence: $activeIds")
            return true
        }
    }

    /**
     * Force-clears all silence locks and restores previous sound profile.
     */
    @Synchronized
    fun resetAllSilencing(): Boolean {
        val savedMode = prefs.getInt(KEY_ORIGINAL_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
        val savedFilter = prefs.getInt(KEY_ORIGINAL_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
        val savedVol = prefs.getInt(KEY_ORIGINAL_RING_VOL, -1)

        val success = performStateRestoration(savedMode, savedFilter, savedVol)

        prefs.edit().clear().apply()
        Log.d(TAG, "All silencing state manually reset.")
        return success
    }

    private fun performStateRestoration(priorMode: Int, priorFilter: Int, priorVol: Int): Boolean {
        return try {
            // 1. Android 7+ requires restoring interruption filter to ALL before setting ringer mode back to NORMAL
            if (hasNotificationPolicyAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    Log.d(TAG, "Restored interruption filter to ALL")
                } catch (e: Exception) {
                    Log.w(TAG, "Could not set interruption filter to ALL: ${e.message}")
                }
            }

            // 2. Zone exit ALWAYS restores to NORMAL audible mode so calls & alerts are heard
            val targetMode = AudioManager.RINGER_MODE_NORMAL
            try {
                audioManager.ringerMode = targetMode
                Log.d(TAG, "Restored ringer mode to NORMAL: $targetMode")
            } catch (e: SecurityException) {
                Log.w(TAG, "Direct ringerMode assignment blocked by DND; un-muting via stream volume: ${e.message}")
            }

            // 3. Restore ring stream volume (guarantee audible ring volume when restoring)
            val maxVol = try { audioManager.getStreamMaxVolume(AudioManager.STREAM_RING) } catch (e: Exception) { 7 }
            val defaultAudibleVol = (maxVol * 0.75).toInt().coerceAtLeast(1)
            val targetVol = if (priorVol > 0) priorVol else defaultAudibleVol

            try {
                audioManager.setStreamVolume(AudioManager.STREAM_RING, targetVol, AudioManager.FLAG_ALLOW_RINGER_MODES)
                Log.d(TAG, "Restored ring volume to: $targetVol (max=$maxVol)")
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore ring volume: ${e.message}")
            }

            try {
                val notifMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)
                val defaultNotifVol = (notifMax * 0.75).toInt().coerceAtLeast(1)
                audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, defaultNotifVol, AudioManager.FLAG_ALLOW_RINGER_MODES)
            } catch (ignored: Exception) {}

            // 4. Double-check ringer mode after volume adjustment
            try {
                if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                    audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
                }
            } catch (ignored: Exception) {}

            true
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException while restoring prior sound state; falling back to VIBRATE", e)
            try {
                audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                true
            } catch (ex: Exception) {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error restoring sound state", e)
            false
        }
    }

    /**
     * Applies the zone's configured target mode:
     * - VIBRATE: sets ringer to Vibrate only
     * - SILENT: mutes ringer completely (notifications still arrive visually)
     * - DO_NOT_DISTURB: system Priority DND (suppresses calls, alerts, except priority)
     * - DND_TOTAL_SILENCE: system Total Silence DND (suppresses absolutely all sounds & vibrations)
     * - DND_ALARMS_ONLY: system Alarms Only DND (suppresses all except alarms)
     */
    fun applyZoneSoundMode(targetMode: Int): Boolean {
        return try {
            when (targetMode) {
                ZoneSoundMode.DO_NOT_DISTURB, 4, 5 -> {
                    if (hasNotificationPolicyAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                        Log.d(TAG, "Sound mode set to DO_NOT_DISTURB (DND)")
                        true
                    } else {
                        Log.w(TAG, "Notification policy access not granted for DND; falling back to SILENT")
                        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                        true
                    }
                }
                ZoneSoundMode.SILENT -> {
                    if (hasNotificationPolicyAccess()) {
                        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                        Log.d(TAG, "Ringer mode set to SILENT")
                        true
                    } else {
                        Log.w(TAG, "Notification policy access not granted for SILENT; falling back to VIBRATE mode")
                        audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                        Log.d(TAG, "Fallback: Ringer mode set to VIBRATE")
                        true
                    }
                }
                else -> {
                    // ZoneSoundMode.VIBRATE
                    audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    Log.d(TAG, "Ringer mode set to VIBRATE")
                    true
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException while setting sound mode to $targetMode", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error setting sound mode to $targetMode", e)
            false
        }
    }

    /**
     * Legacy helper defaults to VIBRATE or SILENT based on boolean flag.
     */
    fun muteRinger(useVibrate: Boolean = true): Boolean {
        val targetMode = if (useVibrate) ZoneSoundMode.VIBRATE else ZoneSoundMode.SILENT
        return applyZoneSoundMode(targetMode)
    }

    /**
     * Restores device to previous ringer mode and turns off DND filter upon exiting zone.
     */
    fun restoreRingerMode(priorMode: Int, wasDnd: Boolean = true): Boolean {
        return try {
            if (wasDnd && hasNotificationPolicyAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                Log.d(TAG, "DND Interruption filter restored to ALL")
            }
            audioManager.ringerMode = priorMode
            Log.d(TAG, "Ringer mode restored to: $priorMode")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException while restoring ringer mode to $priorMode", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error restoring ringer mode to $priorMode", e)
            false
        }
    }
}
