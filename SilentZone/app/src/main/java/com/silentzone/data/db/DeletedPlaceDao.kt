package com.silentzone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.silentzone.data.model.DeletedPlace

@Dao
interface DeletedPlaceDao {

    @Query("SELECT * FROM deleted_places")
    suspend fun getAllDeleted(): List<DeletedPlace>

    @Query("SELECT EXISTS(SELECT 1 FROM deleted_places WHERE placeIdentifier = :identifier)")
    suspend fun isDeleted(identifier: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(deletedPlace: DeletedPlace)

    @Query("DELETE FROM deleted_places WHERE placeIdentifier = :identifier")
    suspend fun remove(identifier: String)

    @Query("DELETE FROM deleted_places WHERE LOWER(name) = LOWER(:name)")
    suspend fun removeByName(name: String)
}
