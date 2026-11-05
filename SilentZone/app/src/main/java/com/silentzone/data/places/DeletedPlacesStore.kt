package com.silentzone.data.places

import android.content.Context
import android.location.Location
import java.util.Locale

/**
 * Places the user deleted, so Nearby search does not keep suggesting them.
 *
 * A suggestion is hidden only if it is the same place: the same name within [SAME_NAME_METERS]
 * (so other branches of a chain elsewhere still show), or practically the same spot
 * ([SAME_SPOT_METERS]). Names are compared in any script (Malayalam, Devanagari, Arabic...).
 */
object DeletedPlacesStore {

    private const val PREFS_NAME = "silentzone_deleted_places"
    private const val KEY_ENTRIES = "entries_v2"
    private const val LEGACY_PREFIX = "del_"
    private const val SAME_NAME_METERS = 400f
    private const val SAME_SPOT_METERS = 20f

    private data class Entry(val name: String, val latitude: Double, val longitude: Double) {
        fun encode() = "${String.format(Locale.US, "%.6f", latitude)}|${String.format(Locale.US, "%.6f", longitude)}|$name"

        companion object {
            fun decode(raw: String): Entry? {
                val parts = raw.split('|', limit = 3)
                if (parts.size != 3) return null
                val lat = parts[0].toDoubleOrNull() ?: return null
                val lng = parts[1].toDoubleOrNull() ?: return null
                return Entry(parts[2], lat, lng)
            }
        }
    }

    @Volatile private var cache: MutableSet<Entry>? = null

    private fun entries(context: Context): MutableSet<Entry> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val loaded = prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty()
                .mapNotNull(Entry::decode).toMutableSet()
            // Older builds stored "del_<name>_<lat>_<lng>" keys with 3-decimal coordinates.
            prefs.all.keys.filter { it.startsWith(LEGACY_PREFIX) }.forEach { key ->
                val parts = key.removePrefix(LEGACY_PREFIX).split('_')
                if (parts.size >= 3) {
                    val lat = parts[parts.size - 2].toDoubleOrNull()
                    val lng = parts[parts.size - 1].toDoubleOrNull()
                    if (lat != null && lng != null) {
                        loaded += Entry(normalize(parts.dropLast(2).joinToString("_")), lat, lng)
                    }
                }
            }
            cache = loaded
            return loaded
        }
    }

    private fun persist(context: Context, set: Set<Entry>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putStringSet(KEY_ENTRIES, set.map { it.encode() }.toSet())
        prefs.all.keys.filter { it.startsWith(LEGACY_PREFIX) }.forEach { editor.remove(it) }
        editor.apply()
    }

    fun markPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double) {
        synchronized(this) {
            val set = entries(context)
            set += Entry(normalize(name), latitude, longitude)
            persist(context, set)
        }
    }

    fun unmarkPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double) {
        synchronized(this) {
            val set = entries(context)
            if (set.removeAll { it.matches(normalize(name), latitude, longitude) }) persist(context, set)
        }
    }

    fun isPlaceDeleted(context: Context, name: String, latitude: Double, longitude: Double): Boolean {
        val normalized = normalize(name)
        return synchronized(this) { entries(context).any { it.matches(normalized, latitude, longitude) } }
    }

    private fun Entry.matches(otherName: String, lat: Double, lng: Double): Boolean {
        val result = FloatArray(1)
        Location.distanceBetween(latitude, longitude, lat, lng, result)
        val distance = result[0]
        if (distance <= SAME_SPOT_METERS) return true
        return name.isNotBlank() && name == otherName && distance <= SAME_NAME_METERS
    }

    internal fun normalize(name: String): String =
        name.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
}
