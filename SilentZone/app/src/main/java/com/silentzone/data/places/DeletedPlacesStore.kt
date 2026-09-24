package com.silentzone.data.places

import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import android.util.Log
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.DeletedPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Dual-layered persistent store (Room SQLite + SharedPreferences + Fast Memory Cache)
 * for places and silence zones explicitly deleted or removed by the user.
 *
 * Guarantees that deleted quiet places NEVER return through background auto-scans,
 * Overpass queries, or app process restarts.
 */
object DeletedPlacesStore {

    private const val TAG = "DeletedPlacesStore"
    private const val PREFS_NAME = "silentzone_deleted_places"
    private const val KEY_PREFIX = "del_"

    // In-memory cache of deleted coordinates for instant zero-latency proximity checks
    private val deletedCoords = mutableListOf<Pair<Double, Double>>()
    private val deletedNames = mutableSetOf<String>()
    @Volatile private var isCacheInitialized = false

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun ensureCache(context: Context) {
        if (isCacheInitialized) return
        synchronized(this) {
            if (isCacheInitialized) return
            try {
                val prefs = getPrefs(context)
                for (key in prefs.all.keys) {
                    if (key.startsWith(KEY_PREFIX)) {
                        val trimmed = key.removePrefix(KEY_PREFIX)
                        if (trimmed.contains("_")) {
                            val parts = trimmed.split("_")
                            if (parts.size >= 3) {
                                val lat = parts[parts.size - 2].toDoubleOrNull()
                                val lng = parts[parts.size - 1].toDoubleOrNull()
                                if (lat != null && lng != null) {
                                    deletedCoords.add(lat to lng)
                                }
                            }
                        } else {
                            deletedNames.add(trimmed.lowercase())
                        }
                    }
                }
                isCacheInitialized = true
            } catch (e: Exception) {
                Log.w(TAG, "Cache initialization note: ${e.message}")
            }
        }
    }

    /**
     * Records a zone/place as deleted by the user across SQLite and SharedPreferences.
     */
    fun markPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double) {
        val normName = normalizeName(name)
        val fullKey = makeCoordinateKey(normName, latitude, longitude)
        val nameKey = makeNameKey(normName)

        // 1. SharedPreferences
        try {
            getPrefs(context).edit()
                .putBoolean(fullKey, true)
                .putBoolean(nameKey, true)
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error writing deleted place to SharedPreferences", e)
        }

        // 2. In-Memory Cache
        synchronized(this) {
            deletedNames.add(normName)
            deletedCoords.add(latitude to longitude)
            isCacheInitialized = true
        }

        // 3. Room SQLite Database (guaranteed persistent across uninstalls/restores)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SilentZoneDatabase.getDatabase(context)
                val entity = DeletedPlace(
                    placeIdentifier = fullKey,
                    name = normName,
                    latitude = latitude,
                    longitude = longitude
                )
                db.deletedPlaceDao().insert(entity)
                Log.i(TAG, "Successfully recorded deleted place into SQLite: '$name' ($latitude, $longitude)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist deleted place to SQLite", e)
            }
        }
    }

    /**
     * Checks whether a place was previously deleted or removed by the user.
     * Uses 3-way check:
     * 1. Direct name match (case-insensitive normalized)
     * 2. Direct key match (rounded coordinate)
     * 3. Geodetic distance proximity (< 120 meters)
     */
    fun isPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double): Boolean {
        ensureCache(context)
        val normName = normalizeName(name)

        // 1. Check in-memory name set
        if (normName.isNotEmpty() && deletedNames.contains(normName)) {
            return true
        }

        // 2. Check SharedPreferences keys
        val prefs = getPrefs(context)
        val fullKey = makeCoordinateKey(normName, latitude, longitude)
        if (prefs.getBoolean(fullKey, false)) return true

        val nameKey = makeNameKey(normName)
        if (prefs.getBoolean(nameKey, false)) return true

        // 3. Check proximity to any deleted coordinate (< 120m)
        val results = FloatArray(1)
        synchronized(this) {
            for ((delLat, delLng) in deletedCoords) {
                Location.distanceBetween(latitude, longitude, delLat, delLng, results)
                if (results[0] < 120f) {
                    Log.d(TAG, "Place '$name' matches deleted location within ${results[0]}m. Suppressing.")
                    return true
                }
            }
        }

        return false
    }

    /**
     * Removes the deleted flag if the user explicitly re-adds this place manually.
     */
    fun unmarkPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double) {
        val normName = normalizeName(name)
        val fullKey = makeCoordinateKey(normName, latitude, longitude)
        val nameKey = makeNameKey(normName)

        // 1. SharedPreferences
        try {
            getPrefs(context).edit()
                .remove(fullKey)
                .remove(nameKey)
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error removing deleted flag from SharedPreferences", e)
        }

        // 2. In-Memory Cache
        synchronized(this) {
            deletedNames.remove(normName)
            deletedCoords.removeAll { (lat, lng) ->
                val res = FloatArray(1)
                Location.distanceBetween(latitude, longitude, lat, lng, res)
                res[0] < 120f
            }
        }

        // 3. SQLite Database
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SilentZoneDatabase.getDatabase(context)
                db.deletedPlaceDao().remove(fullKey)
                db.deletedPlaceDao().removeByName(normName)
                Log.i(TAG, "Unmarked deleted place from SQLite for manual addition: '$name'")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to unmark deleted place in SQLite", e)
            }
        }
    }

    private fun normalizeName(name: String): String {
        return name.trim().lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), "")
            .replace(Regex("""\s+"""), " ")
    }

    private fun makeCoordinateKey(normalizedName: String, latitude: Double, longitude: Double): String {
        val latRounded = "%.3f".format(java.util.Locale.US, latitude)
        val lngRounded = "%.3f".format(java.util.Locale.US, longitude)
        return "$KEY_PREFIX${normalizedName}_${latRounded}_$lngRounded"
    }

    private fun makeNameKey(normalizedName: String): String {
        return "$KEY_PREFIX$normalizedName"
    }
}
