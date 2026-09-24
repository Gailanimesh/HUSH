package com.silentzone.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.geofence.GeofenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Single source of truth for background tracking recovery.
 *
 * Silent Zones are primarily maintained by Android geofencing.
 * RealtimeLocationService is reserved for armed Travel Alarms.
 */
object TrackingCoordinator {

    enum class Reason {
        APP_START,
        BOOT,
        PACKAGE_REPLACED,
        WATCHDOG,
        PERMISSION_CHANGED,
        LOCATION_SETTINGS_CHANGED
    }

    suspend fun reconcile(context: Context, reason: Reason) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val db = SilentZoneDatabase.getDatabase(appContext)
        val geofenceManager = GeofenceManager(appContext)

        if (!hasBackgroundLocation(appContext)) {
            return@withContext
        }

        val activeZones = db.silenceZoneDao().getActiveZones()
        val armedAlarms = db.travelAlarmDao().getArmedAlarms()

        // Request IDs make registration idempotent, so this is safe after any
        // reboot, process death, app update, or watchdog wakeup.
        activeZones.forEach { geofenceManager.addSilenceZoneGeofence(it) }
        armedAlarms.forEach { geofenceManager.addTravelAlarmGeofence(it) }

        LocationMonitorController.syncMonitoringState(
            appContext,
            activeZonesCount = activeZones.size,
            armedAlarmsCount = armedAlarms.size
        )
    }

    private fun hasBackgroundLocation(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val background = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return (fine || coarse) && background
    }
}
