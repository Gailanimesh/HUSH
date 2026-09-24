package com.silentzone.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a location-based travel alarm that alerts the user on entering proximity.
 *
 * @param id Unique identifier
 * @param name User-defined label (e.g., "Central Station Stop", "Transfer Point")
 * @param latitude Geographic latitude
 * @param longitude Geographic longitude
 * @param radius Geofence trigger radius in meters (e.g., 500m)
 * @param isArmed Whether this alarm is actively armed for the current trip
 * @param hasTriggeredThisTrip One-shot trip flag; once triggered, requires manual re-arm
 */
@Entity(tableName = "travel_alarms")
data class TravelAlarm(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radius: Float = 500f,
    val isArmed: Boolean = true,
    val hasTriggeredThisTrip: Boolean = false,
    val vibrationOnly: Boolean = false,
    val ringtoneUri: String? = null,
    val ringtoneTitle: String? = "Default Alarm Tone"
) {
    val geofenceRequestId: String
        get() = "alarm_$id"
}
