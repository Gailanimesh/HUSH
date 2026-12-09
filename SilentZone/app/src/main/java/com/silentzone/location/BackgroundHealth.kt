package com.silentzone.location

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock

/**
 * Remembers whether the background tracker is supposed to be running, so that opening Hush can
 * tell when the phone stopped it behind the user's back, and whether the user has been through
 * their phone maker's background settings.
 */
object BackgroundHealth {

    private const val PREFS = "background_health"
    private const val KEY_WANTED = "tracking_wanted"
    private const val KEY_VENDOR_DONE = "vendor_step_done"
    private const val KEY_INTERRUPTED_AT = "interrupted_at"
    private const val KEY_PAUSED_NOTICE_AT = "paused_notice_at"
    private const val KEY_STOP_CAUSE = "stop_cause"
    private const val KEY_VENDOR_OPENED_AT = "vendor_opened_at"
    private const val KEY_LAST_EXIT_SEEN = "last_exit_seen"
    private const val PAUSED_NOTICE_EVERY_MS = 24 * 60 * 60 * 1000L

    /** Right after a reboot or an update the tracker may legitimately still be starting. */
    const val GRACE_MS = 5 * 60 * 1000L

    /**
     * Phone makers such as Realme close Hush the moment the user changes its battery switches.
     * A stop this soon after Hush sent them to those switches is that, not the phone acting alone.
     */
    const val SWITCH_CHANGE_WINDOW_MS = 15 * 60 * 1000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun setTrackingWanted(context: Context, wanted: Boolean) {
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_WANTED, false) != wanted) prefs.edit().putBoolean(KEY_WANTED, wanted).apply()
    }

    /**
     * The tracker should be running (something is enabled and Hush may run in the background)
     * but is not, and nothing (a reboot, an update) explains it: the phone stopped it and nothing
     * was allowed to bring it back.
     */
    fun wasInterrupted(
        trackingWanted: Boolean,
        canRunInBackground: Boolean,
        trackerRunning: Boolean,
        inGracePeriod: Boolean = false
    ): Boolean = trackingWanted && canRunInBackground && !trackerRunning && !inGracePeriod

    /** Whether Android has the tracker service running, whatever state its location subscription is in. */
    @Suppress("DEPRECATION") // Still returns the caller's own services, which is all we ask about.
    fun isTrackerRunning(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val name = RealtimeLocationService::class.java.name
        return try {
            manager.getRunningServices(Int.MAX_VALUE).any { it.service.className == name }
        } catch (e: SecurityException) {
            RealtimeLocationService.isServiceRunning.value
        }
    }

    /**
     * Call when Hush comes to the screen, before it restarts the tracker. Returns true when the
     * phone had stopped the tracker; the phone-maker step is then shown again, saying when.
     */
    fun checkOnOpen(context: Context, canRunInBackground: Boolean, trackerRunning: Boolean, now: Long): Boolean {
        val prefs = prefs(context)
        val stop = StopRecord.latest(context, prefs.getLong(KEY_LAST_EXIT_SEEN, 0L))
        if (stop != null) prefs.edit().putLong(KEY_LAST_EXIT_SEEN, stop.at).apply()
        val interrupted = wasInterrupted(
            prefs.getBoolean(KEY_WANTED, false), canRunInBackground, trackerRunning, inGracePeriod(context, now)
        ) && !fromSwitchChange(prefs.getLong(KEY_VENDOR_OPENED_AT, 0L), stop?.at, now)
        if (interrupted) {
            prefs.edit()
                .putBoolean(KEY_VENDOR_DONE, false)
                // When Android kept a record, the moment it happened; otherwise when Hush found out.
                .putLong(KEY_INTERRUPTED_AT, stop?.at ?: now)
                .putString(KEY_STOP_CAUSE, stop?.cause?.name)
                .apply()
        }
        return interrupted
    }

    /**
     * Whether the stop came from the user changing the phone maker's switches Hush sent them to
     * at [vendorOpenedAt]. [stoppedAt] is when Android recorded the stop, if it did.
     */
    fun fromSwitchChange(vendorOpenedAt: Long, stoppedAt: Long?, now: Long): Boolean {
        if (vendorOpenedAt <= 0L) return false
        val at = stoppedAt ?: now
        return at >= vendorOpenedAt && at - vendorOpenedAt <= SWITCH_CHANGE_WINDOW_MS
    }

    private fun inGracePeriod(context: Context, now: Long): Boolean {
        if (SystemClock.elapsedRealtime() < GRACE_MS) return true
        val updated = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        } catch (e: Exception) {
            0L
        }
        return now - updated in 0 until GRACE_MS
    }

    /**
     * Places or trips are on but Hush can't watch them (location off or not allowed all the
     * time): tell the user, at most once a day, since they may not open Hush for weeks.
     */
    fun notifyPausedIfDue(context: Context, now: Long) {
        val prefs = prefs(context)
        if (!pausedNoticeDue(prefs.getLong(KEY_PAUSED_NOTICE_AT, 0L), now)) return
        prefs.edit().putLong(KEY_PAUSED_NOTICE_AT, now).apply()
        com.silentzone.alarm.TravelAlarmNotifier(context).showTrackingPaused()
    }

    fun pausedNoticeDue(lastShownAt: Long, now: Long): Boolean =
        lastShownAt <= 0L || now - lastShownAt >= PAUSED_NOTICE_EVERY_MS || now < lastShownAt

    /** Tracking works again: clear the notice so the next pause is announced at once. */
    fun clearPaused(context: Context) {
        val prefs = prefs(context)
        if (prefs.getLong(KEY_PAUSED_NOTICE_AT, 0L) == 0L) return
        prefs.edit().remove(KEY_PAUSED_NOTICE_AT).apply()
        com.silentzone.alarm.TravelAlarmNotifier(context).cancelTrackingPaused()
    }

    /** When Hush last found its tracker stopped, or 0. */
    fun interruptedAt(context: Context): Long = prefs(context).getLong(KEY_INTERRUPTED_AT, 0L)

    fun vendorStepDone(context: Context): Boolean = prefs(context).getBoolean(KEY_VENDOR_DONE, false)

    /** How the phone stopped Hush when it last did, if Android recorded it. */
    fun stopCause(context: Context): StopCause? =
        prefs(context).getString(KEY_STOP_CAUSE, null)?.let { name -> StopCause.entries.firstOrNull { it.name == name } }

    fun markVendorStepDone(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit().putBoolean(KEY_VENDOR_DONE, true).putLong(KEY_VENDOR_OPENED_AT, now).apply()
    }
}
