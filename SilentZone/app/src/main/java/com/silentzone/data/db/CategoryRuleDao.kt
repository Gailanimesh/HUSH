package com.silentzone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.silentzone.data.model.CategoryRule
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryRuleDao {

    @Query("SELECT * FROM category_rules")
    fun getAllRules(): Flow<List<CategoryRule>>

    @Query("SELECT * FROM category_rules WHERE isEnabled = 1")
    suspend fun getEnabledRules(): List<CategoryRule>

    @Query("SELECT * FROM category_rules WHERE categoryKey = :key LIMIT 1")
    suspend fun getRuleByKey(key: String): CategoryRule?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rules: List<CategoryRule>)

    @Update
    suspend fun update(rule: CategoryRule)

    @Query("UPDATE category_rules SET isEnabled = :enabled WHERE categoryKey = :key")
    suspend fun setEnabled(key: String, enabled: Boolean)

    @Query("UPDATE category_rules SET targetMode = :targetMode WHERE categoryKey = :key")
    suspend fun setTargetMode(key: String, targetMode: Int)
}
