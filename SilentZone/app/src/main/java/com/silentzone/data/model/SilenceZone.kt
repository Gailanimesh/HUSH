package com.silentzone.data.model

import android.media.AudioManager
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a silence zone where the phone should automatically mute after dwelling.
 *
 * @param id Unique identifier
 * @param name User-defined label (e.g., "City Church", "Cineplex")
 * @param latitude Geographic latitude
 * @param longitude Geographic longitude
 * @param radius Geofence radius in meters (recommended minimum 100m)
 * @param dwellMinutes Minutes of continuous presence before activating silence
 * @param isActive Whether this zone's geofence is registered with the system
 * @param currentlySilenced Whether the device is currently silenced due to this zone
 * @param priorRingerMode The ringer mode saved before muting (to restore on exit)
 */
@Entity(tableName = "silence_zones")
data class SilenceZone(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radius: Float = 100f,
    val dwellMinutes: Int = 5,
    val isActive: Boolean = true,
    val currentlySilenced: Boolean = false,
    val priorRingerMode: Int = AudioManager.RINGER_MODE_NORMAL,
    val targetMode: Int = AudioManager.RINGER_MODE_VIBRATE,
    val category: String? = null,
    val isAutoDetected: Boolean = false
) {
    val geofenceRequestId: String
        get() = "zone_$id"
}
