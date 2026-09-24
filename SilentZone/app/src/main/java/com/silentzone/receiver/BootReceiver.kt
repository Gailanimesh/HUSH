package com.silentzone.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.silentzone.location.TrackingCoordinator
import com.silentzone.location.WatchdogReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        WatchdogReceiver.scheduleHeartbeat(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                TrackingCoordinator.reconcile(context, TrackingCoordinator.Reason.BOOT)
            } catch (error: Exception) {
                Log.e("BootReceiver", "Boot reconciliation failed", error)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
