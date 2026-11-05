package com.silentzone.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.silentzone.data.model.SilenceZone
import kotlinx.coroutines.flow.Flow

@Dao
interface SilenceZoneDao {

    @Query("SELECT * FROM silence_zones ORDER BY id DESC")
    fun getAllZones(): Flow<List<SilenceZone>>

    @Query("SELECT * FROM silence_zones WHERE isAutoDetected = 0 ORDER BY id DESC")
    fun getManualZones(): Flow<List<SilenceZone>>

    @Query("SELECT * FROM silence_zones WHERE isActive = 1")
    suspend fun getActiveZones(): List<SilenceZone>

    @Query("SELECT * FROM silence_zones WHERE isActive = 1 AND isAutoDetected = 0")
    suspend fun getActiveManualZones(): List<SilenceZone>

    @Query("DELETE FROM silence_zones WHERE isAutoDetected = 1")
    suspend fun purgeAutoDetectedZones(): Int

    @Query("SELECT * FROM silence_zones WHERE id = :id")
    suspend fun getZoneById(id: Long): SilenceZone?

    @Query("SELECT * FROM silence_zones WHERE currentlySilenced = 1 AND isActive = 1")
    suspend fun getSilencedZones(): List<SilenceZone>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(zone: SilenceZone): Long

    @Update
    suspend fun update(zone: SilenceZone)

    @Delete
    suspend fun delete(zone: SilenceZone)

    @Query("UPDATE silence_zones SET currentlySilenced = :silenced, priorRingerMode = :priorMode WHERE id = :id")
    suspend fun updateSilenceState(id: Long, silenced: Boolean, priorMode: Int)

    @Query("UPDATE silence_zones SET isActive = :isActive WHERE id = :id")
    suspend fun updateActiveStatus(id: Long, isActive: Boolean)

    @Query("UPDATE silence_zones SET currentlySilenced = 0 WHERE isActive = 0 AND currentlySilenced = 1")
    suspend fun clearSilenceOnInactiveZones(): Int
}
