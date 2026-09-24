package com.silentzone.data.repository

import com.silentzone.data.db.CategoryRuleDao
import com.silentzone.data.model.CategoryRule
import kotlinx.coroutines.flow.Flow

class CategoryRuleRepository(private val categoryRuleDao: CategoryRuleDao) {

    val allRules: Flow<List<CategoryRule>> = categoryRuleDao.getAllRules()

    suspend fun getEnabledRules(): List<CategoryRule> = categoryRuleDao.getEnabledRules()

    suspend fun getRuleByKey(key: String): CategoryRule? = categoryRuleDao.getRuleByKey(key)

    suspend fun initializeDefaults() {
        categoryRuleDao.insertAll(CategoryRule.defaultRules())
    }

    suspend fun updateRule(rule: CategoryRule) {
        categoryRuleDao.update(rule)
    }

    suspend fun setEnabled(key: String, enabled: Boolean) {
        categoryRuleDao.setEnabled(key, enabled)
    }

    suspend fun setTargetMode(key: String, targetMode: Int) {
        categoryRuleDao.setTargetMode(key, targetMode)
    }
}
