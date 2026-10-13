package com.silentzone.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.silentzone.data.model.TravelAlarm
import kotlinx.coroutines.flow.Flow

@Dao
interface TravelAlarmDao {

    @Query("SELECT * FROM travel_alarms ORDER BY id DESC")
    fun getAllAlarms(): Flow<List<TravelAlarm>>

    @Query("SELECT * FROM travel_alarms WHERE isArmed = 1 AND hasTriggeredThisTrip = 0")
    suspend fun getArmedAlarms(): List<TravelAlarm>

    @Query("SELECT * FROM travel_alarms WHERE id = :id")
    suspend fun getAlarmById(id: Long): TravelAlarm?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alarm: TravelAlarm): Long

    @Update
    suspend fun update(alarm: TravelAlarm)

    @Delete
    suspend fun delete(alarm: TravelAlarm)

    @Query("UPDATE travel_alarms SET isArmed = :isArmed WHERE id = :id")
    suspend fun updateArmedStatus(id: Long, isArmed: Boolean)

    @Query("UPDATE travel_alarms SET hasTriggeredThisTrip = :hasTriggered, isArmed = :isArmed WHERE id = :id")
    suspend fun updateTriggeredStatus(id: Long, hasTriggered: Boolean, isArmed: Boolean)

    // Atomic across geofence and realtime callbacks, including separate DAO instances.
    @Query("UPDATE travel_alarms SET hasTriggeredThisTrip = 1, isArmed = 0 WHERE id = :id AND isArmed = 1 AND hasTriggeredThisTrip = 0")
    suspend fun claimTrigger(id: Long): Int

    @Query("UPDATE travel_alarms SET isArmed = 0 WHERE id != :id")
    suspend fun disarmOtherAlarms(id: Long)
}
