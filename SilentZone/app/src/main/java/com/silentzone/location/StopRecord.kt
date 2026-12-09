package com.silentzone.location

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/** Why Android last ended Hush's process while it was supposed to be watching places. */
enum class StopCause {
    /**
     * Force-stopped, the way Settings' Force stop button does it. Phone makers' battery managers
     * (ColorOS's com.oplus.battery, MIUI's PowerKeeper) use the very same call, so Android can't
     * tell Hush which of the two it was.
     */
    FORCE_STOPPED,
    /** Ended to free memory for other apps. */
    LOW_MEMORY,
    /** Ended for using too much battery or CPU in the background. */
    BATTERY_USE,
    /** Killed some other way, usually a phone maker's own app freezer. */
    OTHER
}

data class Stop(val at: Long, val cause: StopCause)

/**
 * Reads Android's record of how Hush's process ended (Android 11+), so that opening Hush can say
 * when places and trips stopped working and who stopped them.
 */
object StopRecord {

    /** Which [StopCause] an [ApplicationExitInfo] reason is, or null when it wasn't the phone's doing. */
    fun causeFor(reason: Int): StopCause? = when (reason) {
        ApplicationExitInfo.REASON_USER_REQUESTED,
        ApplicationExitInfo.REASON_USER_STOPPED -> StopCause.FORCE_STOPPED
        ApplicationExitInfo.REASON_LOW_MEMORY -> StopCause.LOW_MEMORY
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> StopCause.BATTERY_USE
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_FREEZER,
        ApplicationExitInfo.REASON_OTHER -> StopCause.OTHER
        // Hush's own exit, crash or ANR, a permission change, an update, a reboot: not the phone
        // maker's doing, and already handled elsewhere.
        else -> null
    }

    /**
     * The newest phone-made stop of Hush's main process later than [after], or null when there
     * is none or this Android is too old to keep the record.
     */
    fun latest(context: Context, after: Long): Stop? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val records = try {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 10)
        } catch (e: RuntimeException) {
            return null
        }
        return records
            .asSequence()
            .filter { it.processName == context.packageName && it.timestamp > after }
            .maxByOrNull { it.timestamp }
            ?.let { info -> causeFor(info.reason)?.let { Stop(info.timestamp, it) } }
    }
}
