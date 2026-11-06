package com.silentzone.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.silentzone.geofence.GeofenceManager

/**
 * Controller to orchestrate starting and stopping the RealtimeLocationService
 * based on active silence zones, armed travel alarms, and enabled Auto-Protect category rules.
 */
object LocationMonitorController {

    private const val TAG = "LocationMonitorCtrl"

    fun hasLocationPermission(context: Context): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return fineLocation || coarseLocation
    }

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /** Returns true when the tracker is running or Android accepted the request to start it. */
    fun startMonitoring(context: Context): Boolean {
        if (!hasLocationPermission(context)) {
            Log.w(TAG, "Cannot start monitoring without location permission.")
            return false
        }

        if (RealtimeLocationService.isServiceRunning.value) {
            Log.d(TAG, "RealtimeLocationService is already active.")
            return true
        }

        return try {
            val intent = Intent(context, RealtimeLocationService::class.java).apply {
                action = RealtimeLocationService.ACTION_START_MONITORING
            }
            ContextCompat.startForegroundService(context, intent)
            Log.d(TAG, "Requested RealtimeLocationService start.")
            true
        } catch (e: Exception) {
            // Typically ForegroundServiceStartNotAllowedException: started from the background
            // without one of Android's exemptions (battery exemption, exact alarm, geofence...).
            Log.e(TAG, "Failed to start RealtimeLocationService safely: ${e.message}")
            false
        }
    }

    fun stopMonitoring(context: Context) {
        try {
            context.stopService(Intent(context, RealtimeLocationService::class.java))
            Log.d(TAG, "Requested RealtimeLocationService stop.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop RealtimeLocationService", e)
        }
    }

    /**
     * Tracks saved zones and armed alarms; discovery categories alone do not enable tracking.
     * Returns true when tracking is needed and the tracker is running or starting.
     */
    fun syncMonitoringState(
        context: Context,
        activeZonesCount: Int,
        armedAlarmsCount: Int,
        enabledRulesCount: Int = 0
    ): Boolean {
        Log.d(TAG, "syncMonitoringState: zones=$activeZonesCount, alarms=$armedAlarmsCount, rules=$enabledRulesCount")
        val needsActiveTracking = ProximityPolicy.needsTracking(activeZonesCount, armedAlarmsCount)
        BackgroundHealth.setTrackingWanted(context, needsActiveTracking)
        return if (needsActiveTracking) {
            startMonitoring(context)
        } else {
            stopMonitoring(context)
            GeofenceManager(context.applicationContext).removeLeash()
            false
        }
    }

    /**
     * Alias for syncMonitoringState with backwards compatibility.
     */
    fun checkAndSync(
        context: Context,
        activeZonesCount: Int,
        armedAlarmsCount: Int,
        enabledRulesCount: Int = 0
    ) {
        syncMonitoringState(context, activeZonesCount, armedAlarmsCount, enabledRulesCount)
    }
}
