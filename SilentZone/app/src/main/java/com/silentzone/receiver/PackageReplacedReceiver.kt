package com.silentzone.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.silentzone.location.TrackingCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                TrackingCoordinator.reconcile(context, TrackingCoordinator.Reason.PACKAGE_REPLACED)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
