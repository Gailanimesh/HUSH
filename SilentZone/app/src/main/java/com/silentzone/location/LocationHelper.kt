package com.silentzone.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Resilient location helper supporting Fused Location and Android LocationManager fallbacks.
 */
class LocationHelper(private val context: Context) {

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationEnabled(): Boolean {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getFreshHighAccuracyLocation(timeoutMs: Long = 6000L): Location? {
        if (!hasLocationPermission()) return null

        // 1. Check if we already have a valid last known location from Fused client
        var fallbackLoc: Location? = null
        try {
            fallbackLoc = fusedLocationClient.lastLocation.await()
        } catch (ignored: Exception) {}

        // If no Fused last location, check hardware LocationManager providers
        if (fallbackLoc == null) {
            fallbackLoc = getHardwareLocation()
        }

        // 2. Try to get a fresh high-accuracy GPS fix within timeoutMs
        val cts = CancellationTokenSource()
        try {
            val freshLocation = withTimeoutOrNull(timeoutMs) {
                fusedLocationClient.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cts.token
                ).await()
            }
            if (freshLocation != null) return freshLocation
        } catch (ignored: Exception) {
        } finally {
            // Stops the GPS request if the timeout gave up on it; a no-op once it has answered.
            cts.cancel()
        }

        // 3. Return best available cached location if fresh fix timed out
        return fallbackLoc ?: getCurrentLocation()
    }

    /**
     * A fix that is safe to act on without the user watching: freshly measured, or a cached one
     * no older than [ProximityPolicy.MAX_RECOVERY_FIX_AGE_MS]. Never returns an hours-old location.
     */
    @SuppressLint("MissingPermission")
    suspend fun getRecoveryFix(timeoutMs: Long = 8_000L): Location? {
        if (!hasLocationPermission()) return null
        fun Location.usable(): Boolean {
            val age = android.os.SystemClock.elapsedRealtime() - elapsedRealtimeNanos / 1_000_000L
            return ProximityPolicy.usableForRecovery(hasAccuracy(), accuracy, age)
        }
        try {
            val cts = CancellationTokenSource()
            val fresh = withTimeoutOrNull(timeoutMs) {
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
            }
            if (fresh == null) cts.cancel()
            if (fresh?.usable() == true) return fresh
        } catch (ignored: Exception) {
        }
        return try {
            fusedLocationClient.lastLocation.await()?.takeIf { it.usable() }
        } catch (ignored: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun getHardwareLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var bestLocation: Location? = null
        for (provider in providers) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    val loc = lm.getLastKnownLocation(provider)
                    if (loc != null) {
                        if (bestLocation == null || loc.time > bestLocation.time) {
                            bestLocation = loc
                        }
                    }
                }
            } catch (ignored: Exception) {}
        }
        return bestLocation
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(): Location? {
        if (!hasLocationPermission()) return null

        // 1. Fused lastKnown location (do not discard valid coordinates)
        try {
            val lastKnown = fusedLocationClient.lastLocation.await()
            if (lastKnown != null) {
                return lastKnown
            }
        } catch (ignored: Exception) {}

        // 2. Hardware LocationManager (GPS, Network, Passive)
        val hardwareLoc = getHardwareLocation()
        if (hardwareLoc != null) return hardwareLoc

        // 3. Active fresh request with 4s timeout
        try {
            val cts = CancellationTokenSource()
            val freshLocation = withTimeoutOrNull(4000L) {
                fusedLocationClient.getCurrentLocation(
                    Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    cts.token
                ).await()
            }
            if (freshLocation != null) return freshLocation
        } catch (ignored: Exception) {}

        return null
    }
}
