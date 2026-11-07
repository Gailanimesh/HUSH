package com.silentzone.geofence

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm

/**
 * Manages registration and removal of Geofences via Google Play Services GeofencingClient.
 *
 * Implements PRD §4 rules:
 * - Silence Zones use DWELL transition with configurable loiter delay + EXIT transition
 * - Travel Alarms use ENTER transition
 * - Radius boundaries enforced per PRD guidelines
 */
class GeofenceManager(private val context: Context) {

    private val geofencingClient: GeofencingClient = LocationServices.getGeofencingClient(context)

    companion object {
        private const val TAG = "GeofenceManager"
        const val ACTION_GEOFENCE_EVENT = "com.silentzone.ACTION_GEOFENCE_EVENT"
        const val MIN_ZONE_RADIUS_METERS = 100f
        const val MIN_ALARM_RADIUS_METERS = 100f
    }

    private val geofencePendingIntent: PendingIntent by lazy {
        val intent = Intent(context, GeofenceBroadcastReceiver::class.java).apply {
            action = ACTION_GEOFENCE_EVENT
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    fun hasRequiredPermissions(): Boolean {
        val fineLocationGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val backgroundGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return fineLocationGranted && backgroundGranted
    }

    /**
     * Registers a Silence Zone geofence with DWELL and EXIT transitions.
     * PRD §4.3: Loiter delay mapped to dwell period.
     */
    fun addSilenceZoneGeofence(zone: SilenceZone) {
        if (!hasRequiredPermissions()) {
            Log.w(TAG, "Cannot register SilenceZone geofence without location permissions: ${zone.id}")
            return
        }

        val effectiveRadius = zone.radius.coerceAtLeast(MIN_ZONE_RADIUS_METERS)
        val isImmediate = zone.dwellMinutes <= 0

        val geofenceBuilder = Geofence.Builder()
            .setRequestId(zone.geofenceRequestId)
            .setCircularRegion(zone.latitude, zone.longitude, effectiveRadius)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)

        if (isImmediate) {
            geofenceBuilder.setTransitionTypes(
                Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT
            )
        } else {
            val dwellMillis = (zone.dwellMinutes * 60 * 1000).coerceAtLeast(15_000)
            geofenceBuilder
                .setTransitionTypes(
                    Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT
                )
                .setLoiteringDelay(dwellMillis)
        }

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(
                GeofencingRequest.INITIAL_TRIGGER_ENTER or GeofencingRequest.INITIAL_TRIGGER_DWELL
            )
            .addGeofence(geofenceBuilder.build())
            .build()

        try {
            geofencingClient.addGeofences(request, geofencePendingIntent)
                .addOnSuccessListener {
                    Log.d(TAG, "Successfully registered SilenceZone geofence: ${zone.name} (${zone.geofenceRequestId}, dwell=${zone.dwellMinutes}m)")
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to register SilenceZone geofence: ${zone.name}", e)
                }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException registering geofence for zone ${zone.id}", e)
        }
    }

    /**
     * Registers a Travel Alarm geofence with ENTER transition.
     */
    fun addTravelAlarmGeofence(alarm: TravelAlarm) {
        if (!hasRequiredPermissions()) {
            Log.w(TAG, "Cannot register TravelAlarm geofence without location permissions: ${alarm.id}")
            return
        }

        val effectiveRadius = alarm.radius.coerceAtLeast(MIN_ALARM_RADIUS_METERS)

        val geofence = Geofence.Builder()
            .setRequestId(alarm.geofenceRequestId)
            .setCircularRegion(alarm.latitude, alarm.longitude, effectiveRadius)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
            .build()

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        try {
            geofencingClient.addGeofences(request, geofencePendingIntent)
                .addOnSuccessListener {
                    Log.d(TAG, "Successfully registered TravelAlarm geofence: ${alarm.name} (${alarm.geofenceRequestId})")
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to register TravelAlarm geofence: ${alarm.name}", e)
                }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException registering geofence for alarm ${alarm.id}", e)
        }
    }

    /**
     * The leash: an EXIT geofence centred on the user. If the live tracker has been stopped and the
     * user walks or drives out of it, Play Services wakes Hush, which is one of the events Android
     * allows to restart a foreground service from the background. Re-adding the same request id
     * replaces the old circle.
     */
    fun setLeash(latitude: Double, longitude: Double) {
        if (!hasRequiredPermissions()) return
        val fence = Geofence.Builder()
            .setRequestId(GeofenceBroadcastReceiver.LEASH_ID)
            .setCircularRegion(latitude, longitude, com.silentzone.location.ProximityPolicy.LEASH_RADIUS_METERS)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
        // No initial trigger: the user is inside the circle it was just drawn around.
        val request = GeofencingRequest.Builder().setInitialTrigger(0).addGeofence(fence).build()
        try {
            geofencingClient.addGeofences(request, geofencePendingIntent)
                .addOnFailureListener { e -> Log.w(TAG, "Could not set the leash geofence", e) }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException setting the leash geofence", e)
        }
    }

    fun removeLeash() {
        try {
            geofencingClient.removeGeofences(listOf(GeofenceBroadcastReceiver.LEASH_ID))
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove the leash geofence: ${e.message}")
        }
    }

    fun removeSilenceZoneGeofence(zoneId: Long) {
        val requestId = "zone_$zoneId"
        try {
            geofencingClient.removeGeofences(listOf(requestId))
                .addOnSuccessListener {
                    Log.d(TAG, "Removed geofence for zone: $requestId")
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to remove geofence for zone: $requestId", e)
                }
        } catch (e: Exception) {
            Log.w(TAG, "Exception safely caught while removing geofence for zone $requestId: ${e.message}")
        }
    }

    fun removeTravelAlarmGeofence(alarmId: Long) {
        val requestId = "alarm_$alarmId"
        try {
            geofencingClient.removeGeofences(listOf(requestId))
                .addOnSuccessListener {
                    Log.d(TAG, "Removed geofence for alarm: $requestId")
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to remove geofence for alarm: $requestId", e)
                }
        } catch (e: Exception) {
            Log.w(TAG, "Exception safely caught while removing geofence for alarm $requestId: ${e.message}")
        }
    }
}
