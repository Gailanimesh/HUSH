package com.silentzone.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.silentzone.location.TrackingCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reboots clear every Play Services geofence and stop the realtime service. Hand recovery to the
 * coordinator, which re-registers geofences, applies any enter/exit missed while the phone was
 * off and restarts tracking.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> TrackingCoordinator.Reason.BOOT
            Intent.ACTION_MY_PACKAGE_REPLACED -> TrackingCoordinator.Reason.PACKAGE_REPLACED
            else -> return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                TrackingCoordinator.reconcile(context, reason)
            } catch (e: Exception) {
                Log.e("BootReceiver", "Recovery after $reason failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
