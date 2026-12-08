package com.silentzone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.silentzone.data.model.CategoryRule

@Dao
interface CategoryRuleDao {

    @Query("SELECT * FROM category_rules WHERE categoryKey = :key LIMIT 1")
    suspend fun getRuleByKey(key: String): CategoryRule?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rules: List<CategoryRule>)
}
