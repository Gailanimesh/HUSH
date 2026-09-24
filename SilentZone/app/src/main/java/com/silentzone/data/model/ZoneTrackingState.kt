package com.silentzone.data.model

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "zone_tracking_states",
    primaryKeys = ["zoneId"],
    indices = [Index("state")]
)
data class ZoneTrackingState(
    val zoneId: Long,
    val state: String = State.OUTSIDE,
    val stateSinceEpochMs: Long = 0L,
    val dwellDeadlineEpochMs: Long? = null,
    val lastVerifiedAtEpochMs: Long? = null,
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastAccuracyMeters: Float? = null
) {
    object State {
        const val OUTSIDE = "OUTSIDE"
        const val ENTER_PENDING = "ENTER_PENDING"
        const val DWELLING = "DWELLING"
        const val SILENCED = "SILENCED"
        const val EXIT_PENDING = "EXIT_PENDING"
    }
}
