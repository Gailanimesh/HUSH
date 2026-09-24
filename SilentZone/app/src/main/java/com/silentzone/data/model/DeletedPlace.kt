package com.silentzone.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persistent SQLite record of places and silence zones deleted by the user.
 * Guaranteed to persist across app restarts, reboots, and background scans.
 */
@Entity(tableName = "deleted_places")
data class DeletedPlace(
    @PrimaryKey
    val placeIdentifier: String, // Normalized name or coordinate hash
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val deletedAt: Long = System.currentTimeMillis()
)
