package com.silentzone.data.db

import androidx.room.*
import com.silentzone.data.model.ZoneTrackingState

@Dao
interface ZoneTrackingStateDao {
    @Query("SELECT * FROM zone_tracking_states WHERE zoneId = :zoneId")
    suspend fun get(zoneId: Long): ZoneTrackingState?

    @Query("SELECT * FROM zone_tracking_states")
    suspend fun getAll(): List<ZoneTrackingState>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: ZoneTrackingState)

    @Query("DELETE FROM zone_tracking_states WHERE zoneId = :zoneId")
    suspend fun delete(zoneId: Long)

    @Query("DELETE FROM zone_tracking_states WHERE zoneId NOT IN (SELECT id FROM silence_zones)")
    suspend fun deleteOrphans(): Int
}
