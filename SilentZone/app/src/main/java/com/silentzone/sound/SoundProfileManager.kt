package com.silentzone.sound

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.provider.Settings
import android.util.Log

/**
 * Sound modes a zone can apply. Values 0/1 intentionally match
 * AudioManager.RINGER_MODE_SILENT / RINGER_MODE_VIBRATE so rows written by older builds stay valid.
 */
object ZoneSoundMode {
    const val SILENT = 0
    const val VIBRATE = 1
    const val DO_NOT_DISTURB = 3

    // Written by earlier builds; still honoured so existing zones keep their behaviour.
    const val LEGACY_DND_TOTAL_SILENCE = 4
    const val LEGACY_DND_ALARMS_ONLY = 5

    /** Collapses legacy values onto the three modes the UI offers. */
    fun normalize(mode: Int): Int = when (mode) {
        SILENT -> SILENT
        DO_NOT_DISTURB, LEGACY_DND_TOTAL_SILENCE, LEGACY_DND_ALARMS_ONLY -> DO_NOT_DISTURB
        else -> VIBRATE
    }

    /** Silent is named with DND on phones that turn Do Not Disturb on with it; see [SilentBehaviour]. */
    fun getLabel(mode: Int): String = when (normalize(mode)) {
        SILENT -> if (SilentBehaviour.bringsDnd) "Silent + DND" else "Silent"
        DO_NOT_DISTURB -> "Do Not Disturb"
        else -> "Vibrate"
    }

    /** The mode inside a sentence: "Your phone is on silent with Do Not Disturb until you leave." */
    fun inSentence(mode: Int): String = when (normalize(mode)) {
        SILENT -> if (SilentBehaviour.bringsDnd) "silent with Do Not Disturb" else "silent"
        DO_NOT_DISTURB -> "Do Not Disturb"
        else -> "vibrate"
    }

    /** Silent and DND need "Do Not Disturb access"; vibrate works without it. */
    fun needsPolicyAccess(mode: Int): Boolean = normalize(mode) != VIBRATE

    /**
     * Higher wins when several overlapping zones hold the phone at once. Silent outranks Do Not
     * Disturb: on Android 9+ it is Do Not Disturb with the ringer's vibration muted as well.
     */
    internal fun strictness(mode: Int): Int = when (mode) {
        LEGACY_DND_TOTAL_SILENCE -> 5
        LEGACY_DND_ALARMS_ONLY -> 4
        SILENT -> 3
        DO_NOT_DISTURB -> 2
        else -> 1
    }
}

/**
 * Whether this phone turns on Do Not Disturb when an app silences it. Stock Android does (and so
 * does a Realme with Android 13, checked); some phone makers may not. Hush learns it the first
 * time a Silent place takes hold, so the name and the editor's explanation are true on each phone.
 */
object SilentBehaviour {
    const val UNKNOWN = 0
    const val BRINGS_DND = 1
    const val PLAIN = 2

    private const val PREFS = "silent_behaviour"
    private const val KEY = "behaviour"

    @Volatile
    var value: Int = UNKNOWN
        private set

    /** Until Hush has seen otherwise, assume what stock Android does. */
    val bringsDnd: Boolean get() = value != PLAIN

    fun load(context: Context) {
        value = prefs(context).getInt(KEY, UNKNOWN)
    }

    internal fun record(context: Context, bringsDnd: Boolean) {
        val next = if (bringsDnd) BRINGS_DND else PLAIN
        if (next == value) return
        value = next
        prefs(context).edit().putInt(KEY, next).apply()
    }

    @androidx.annotation.VisibleForTesting
    fun resetForTests() {
        value = UNKNOWN
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Owns every ringer / Do-Not-Disturb change the app makes.
 *
 * - The phone's real state is snapshotted when the first zone takes hold and restored exactly
 *   (ringer mode, interruption filter, ring volume) when the last zone lets go. Nothing is forced
 *   to "Normal": a phone that was on vibrate before entering goes back to vibrate.
 * - Each zone registers a hold with its own mode. While several zones overlap the strictest
 *   mode is applied; releasing one re-applies the strictest of the rest.
 * - State lives in SharedPreferences so it survives process death and reboots.
 */
class SoundProfileManager(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "SoundProfileManager"
        private const val PREFS_NAME = "silentzone_sound_state"
        private const val KEY_IS_SILENCED = "is_silenced_by_app"
        private const val KEY_ORIGINAL_RINGER_MODE = "original_ringer_mode"
        private const val KEY_ORIGINAL_FILTER = "original_interruption_filter"
        private const val KEY_ORIGINAL_RING_VOL = "original_ring_volume"
        private const val KEY_HOLDS = "zone_holds" // "zoneId:mode" entries
        private const val KEY_LEGACY_ACTIVE_ZONE_IDS = "active_silencing_zone_ids"

        /** All instances share one lock: receivers and the service each build their own manager. */
        private val lock = Any()
    }

    fun hasNotificationPolicyAccess(): Boolean = notificationManager.isNotificationPolicyAccessGranted

    fun getCurrentRingerMode(): Int = audioManager.ringerMode

    fun isAppSilencing(): Boolean = synchronized(lock) { readHolds().isNotEmpty() }

    /** Zone ids currently holding the phone quiet. */
    fun heldZoneIds(): Set<Long> = synchronized(lock) { readHolds().keys }

    /**
     * Registers [zoneId] as holding the phone in [targetMode] and applies the effective mode.
     * Returns false (and leaves no hold behind) if the change was refused by the system.
     */
    fun captureAndApplyZone(zoneId: Long, targetMode: Int): Boolean = synchronized(lock) {
        val holds = readHolds()
        val firstHold = holds.isEmpty() || !prefs.getBoolean(KEY_IS_SILENCED, false)
        if (firstHold) snapshotCurrentState()

        holds[zoneId] = effectiveModeFor(targetMode)
        writeHolds(holds)

        val applied = applyMode(strictest(holds))
        if (!applied) {
            holds.remove(zoneId)
            writeHolds(holds)
            if (holds.isEmpty()) clearSnapshot()
        }
        applied
    }

    /**
     * Drops [zoneId]'s hold. If no holds remain (or [forceFullRestore]) the snapshot taken on
     * entry is restored; otherwise the strictest remaining zone's mode is re-applied.
     */
    fun releaseZoneAndRestore(zoneId: Long, forceFullRestore: Boolean = false): Boolean =
        synchronized(lock) {
            val holds = readHolds()
            holds.remove(zoneId)
            if (holds.isEmpty() || forceFullRestore) {
                restoreSnapshotAndClear()
            } else {
                writeHolds(holds)
                applyMode(strictest(holds))
            }
        }

    /** Removes holds for zones that are no longer silenced (deleted, disabled, missed exit). */
    fun pruneHolds(stillSilencedZoneIds: Set<Long>): Boolean = synchronized(lock) {
        val holds = readHolds()
        val stale = holds.keys - stillSilencedZoneIds
        if (stale.isEmpty()) return@synchronized true
        stale.forEach { holds.remove(it) }
        Log.i(TAG, "Pruned stale sound holds: $stale")
        if (holds.isEmpty()) restoreSnapshotAndClear()
        else {
            writeHolds(holds)
            applyMode(strictest(holds))
        }
    }

    /** Restores the pre-entry state and forgets every hold. */
    fun resetAllSilencing(): Boolean = synchronized(lock) { restoreSnapshotAndClear() }

    // --- internals -------------------------------------------------------------------------

    /** Silent/DND fall back to vibrate when DND access has not been granted. */
    private fun effectiveModeFor(targetMode: Int): Int =
        if (ZoneSoundMode.needsPolicyAccess(targetMode) && !hasNotificationPolicyAccess()) {
            ZoneSoundMode.VIBRATE
        } else {
            targetMode
        }

    private fun strictest(holds: Map<Long, Int>): Int =
        holds.values.maxByOrNull { ZoneSoundMode.strictness(it) } ?: ZoneSoundMode.VIBRATE

    private fun snapshotCurrentState() {
        val ringVolume = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_RING) }
            .getOrDefault(-1)
        prefs.edit()
            .putBoolean(KEY_IS_SILENCED, true)
            // The real mode: with Do Not Disturb on, getRingerMode() says silent even on vibrate.
            .putInt(KEY_ORIGINAL_RINGER_MODE, internalRingerMode())
            .putInt(KEY_ORIGINAL_FILTER, notificationManager.currentInterruptionFilter)
            .putInt(KEY_ORIGINAL_RING_VOL, ringVolume)
            .apply()
    }

    private fun clearSnapshot() {
        prefs.edit()
            .putBoolean(KEY_IS_SILENCED, false)
            .remove(KEY_ORIGINAL_RINGER_MODE)
            .remove(KEY_ORIGINAL_FILTER)
            .remove(KEY_ORIGINAL_RING_VOL)
            .remove(KEY_HOLDS)
            .remove(KEY_LEGACY_ACTIVE_ZONE_IDS)
            .apply()
    }

    private fun restoreSnapshotAndClear(): Boolean {
        if (!prefs.getBoolean(KEY_IS_SILENCED, false)) {
            clearSnapshot()
            return true
        }
        val ringer = prefs.getInt(KEY_ORIGINAL_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
        val filter = prefs.getInt(KEY_ORIGINAL_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
        val volume = prefs.getInt(KEY_ORIGINAL_RING_VOL, -1)
        val restored = restoreState(ringer, filter, volume)
        clearSnapshot()
        return restored
    }

    private fun restoreState(ringer: Int, filter: Int, ringVolume: Int): Boolean {
        var ok = true
        val policyAccess = hasNotificationPolicyAccess()

        // 1. Interruption filter first: the ringer cannot leave silent while DND is still on.
        val validFilter = filter in NotificationManager.INTERRUPTION_FILTER_ALL..NotificationManager.INTERRUPTION_FILTER_ALARMS
        if (policyAccess && validFilter && notificationManager.currentInterruptionFilter != filter) {
            try {
                notificationManager.setInterruptionFilter(filter)
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore interruption filter $filter", e)
                ok = false
            }
        }

        // 2. Ringer mode exactly as it was.
        val validRinger = ringer in AudioManager.RINGER_MODE_SILENT..AudioManager.RINGER_MODE_NORMAL
        if (validRinger && internalRingerMode() != ringer) {
            try {
                // While Do Not Disturb is on, Android keeps a silenced ringer silent whatever an
                // app asks, so lift it for a moment; the user's own filter is put back below.
                if (policyAccess && ringer != AudioManager.RINGER_MODE_SILENT &&
                    internalRingerMode() == AudioManager.RINGER_MODE_SILENT &&
                    notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                ) {
                    notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                }
                audioManager.ringerMode = ringer
            } catch (e: SecurityException) {
                Log.w(TAG, "Ringer restore to $ringer refused", e)
                ok = false
            }
        }

        // Android 9+ may turn Do Not Disturb off when an app moves the ringer out of silent, which
        // would drop a user's own Do Not Disturb that was on before the zone. Put it back.
        if (policyAccess && validFilter && notificationManager.currentInterruptionFilter != filter) {
            runCatching { notificationManager.setInterruptionFilter(filter) }
                .onFailure { Log.w(TAG, "Could not re-apply interruption filter $filter", it) }
        }

        // 3. Ring volume only matters when the phone rings again.
        if (ringer == AudioManager.RINGER_MODE_NORMAL && ringVolume > 0 &&
            audioManager.getStreamVolume(AudioManager.STREAM_RING) != ringVolume
        ) {
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_RING, ringVolume, 0) }
                .onFailure { Log.w(TAG, "Could not restore ring volume", it) }
        }
        Log.d(TAG, "Restored ringer=$ringer filter=$filter volume=$ringVolume ok=$ok")
        return ok
    }

    /** Applies [mode]; DND filters are only touched when we have access. */
    private fun applyMode(mode: Int): Boolean {
        val snapshotFilter = prefs.getInt(KEY_ORIGINAL_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
        val policyAccess = hasNotificationPolicyAccess()
        return try {
            when (mode) {
                ZoneSoundMode.DO_NOT_DISTURB,
                ZoneSoundMode.LEGACY_DND_TOTAL_SILENCE,
                ZoneSoundMode.LEGACY_DND_ALARMS_ONLY -> {
                    if (!policyAccess) return audioVibrate()
                    val filter = when (mode) {
                        ZoneSoundMode.LEGACY_DND_TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
                        ZoneSoundMode.LEGACY_DND_ALARMS_ONLY -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                        else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    }
                    // Priority DND keeps the user's starred-contact exceptions working, so the
                    // ringer itself is left alone. Coming down from a Silent zone, unmute it first:
                    // the ringer can only leave silent while Do Not Disturb is off.
                    val snapshotRinger = prefs.getInt(KEY_ORIGINAL_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
                    if (internalRingerMode() == AudioManager.RINGER_MODE_SILENT &&
                        snapshotRinger != AudioManager.RINGER_MODE_SILENT
                    ) {
                        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                        audioManager.ringerMode = snapshotRinger
                    }
                    notificationManager.setInterruptionFilter(filter)
                    true
                }
                ZoneSoundMode.SILENT -> {
                    if (!policyAccess) return audioVibrate()
                    enterSilent()
                }
                else -> {
                    if (policyAccess) leaveOurDnd(snapshotFilter)
                    audioVibrate()
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "System refused sound mode $mode", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply sound mode $mode", e)
            false
        }
    }

    /** When downgrading from a DND zone to a ringer-only zone, put the user's own filter back. */
    private fun leaveOurDnd(snapshotFilter: Int) {
        if (notificationManager.currentInterruptionFilter != snapshotFilter &&
            snapshotFilter in NotificationManager.INTERRUPTION_FILTER_ALL..NotificationManager.INTERRUPTION_FILTER_ALARMS
        ) {
            notificationManager.setInterruptionFilter(snapshotFilter)
        }
    }

    /**
     * Android 9+ turns an app's request for silent into "turn on Do Not Disturb" and only mutes
     * the ringer if it was ringing: from vibrate the phone keeps vibrating (seen on a Realme with
     * Android 13). Passing through Normal first makes it truly silent, with no ring and no
     * vibration. Do Not Disturb still comes on with it; Android doesn't let an app avoid that.
     */
    private fun enterSilent(): Boolean {
        // Already silent: leave it, or every re-apply would flicker Do Not Disturb off and on.
        if (internalRingerMode() == AudioManager.RINGER_MODE_SILENT) {
            if (audioManager.ringerMode != AudioManager.RINGER_MODE_SILENT) {
                audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
            }
            return true
        }
        val filterBefore = notificationManager.currentInterruptionFilter
        if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        }
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        // Learn whether this phone brings Do Not Disturb with silent (only knowable if it was off).
        if (filterBefore == NotificationManager.INTERRUPTION_FILTER_ALL) {
            SilentBehaviour.record(
                appContext,
                notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
            )
        }
        val reached = internalRingerMode() == AudioManager.RINGER_MODE_SILENT
        if (!reached) Log.w(TAG, "Phone stayed at ringer ${internalRingerMode()} after asking for silent")
        return true
    }

    /**
     * The ringer mode the phone actually uses. [AudioManager.getRingerMode] reports "silent"
     * whenever Do Not Disturb is on, even while the phone still vibrates.
     */
    private fun internalRingerMode(): Int =
        runCatching { Settings.Global.getInt(appContext.contentResolver, Settings.Global.MODE_RINGER) }
            .getOrDefault(audioManager.ringerMode)

    private fun audioVibrate(): Boolean {
        audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        return true
    }

    private fun readHolds(): MutableMap<Long, Int> {
        val holds = mutableMapOf<Long, Int>()
        prefs.getStringSet(KEY_HOLDS, emptySet())?.forEach { entry ->
            val (id, mode) = entry.split(':').let { it.getOrNull(0) to it.getOrNull(1) }
            val zoneId = id?.toLongOrNull() ?: return@forEach
            holds[zoneId] = mode?.toIntOrNull() ?: ZoneSoundMode.VIBRATE
        }
        // Migrate holds written by builds that only stored ids.
        prefs.getStringSet(KEY_LEGACY_ACTIVE_ZONE_IDS, emptySet())?.forEach { id ->
            id.toLongOrNull()?.let { holds.putIfAbsent(it, ZoneSoundMode.VIBRATE) }
        }
        return holds
    }

    private fun writeHolds(holds: Map<Long, Int>) {
        prefs.edit()
            .putStringSet(KEY_HOLDS, holds.map { (id, mode) -> "$id:$mode" }.toSet())
            .remove(KEY_LEGACY_ACTIVE_ZONE_IDS)
            .apply()
    }
}
