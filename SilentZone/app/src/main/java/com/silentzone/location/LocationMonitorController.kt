package com.silentzone.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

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

    fun startMonitoring(context: Context) {
        if (!hasLocationPermission(context)) {
            Log.w(TAG, "Cannot start monitoring without location permission.")
            return
        }

        if (RealtimeLocationService.isServiceRunning.value) {
            Log.d(TAG, "RealtimeLocationService is already active.")
            return
        }

        try {
            val intent = Intent(context, RealtimeLocationService::class.java).apply {
                action = RealtimeLocationService.ACTION_START_MONITORING
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
            Log.d(TAG, "Requested RealtimeLocationService start.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start RealtimeLocationService safely: ${e.message}")
        }
    }

    fun stopMonitoring(context: Context) {
        try {
            val intent = Intent(context, RealtimeLocationService::class.java).apply {
                action = RealtimeLocationService.ACTION_STOP_MONITORING
            }
            context.startService(intent)
            Log.d(TAG, "Requested RealtimeLocationService stop.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop RealtimeLocationService", e)
        }
    }

    /**
     * Synchronizes the RealtimeLocationService state.
     * Geofencing (via GeofenceManager) is the primary 24/7 background mechanism for Silence Zones,
     * consuming 0% CPU and zero wake locks.
     * RealtimeLocationService (FGS) is an explicit on-demand active tracking mode, reserved strictly
     * for armed Travel Alarms requiring continuous proximity evaluation during transit.
     */
    fun syncMonitoringState(
        context: Context,
        activeZonesCount: Int,
        armedAlarmsCount: Int,
        enabledRulesCount: Int = 0
    ) {
        Log.d(TAG, "syncMonitoringState: zones=$activeZonesCount, alarms=$armedAlarmsCount, rules=$enabledRulesCount")
        val needsActiveTracking = armedAlarmsCount > 0
        if (needsActiveTracking) {
            startMonitoring(context)
        } else {
            stopMonitoring(context)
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
