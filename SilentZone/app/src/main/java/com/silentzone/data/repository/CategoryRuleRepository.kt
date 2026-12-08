package com.silentzone.data.repository

import com.silentzone.data.db.CategoryRuleDao
import com.silentzone.data.model.CategoryRule

class CategoryRuleRepository(private val categoryRuleDao: CategoryRuleDao) {

    suspend fun getRuleByKey(key: String): CategoryRule? = categoryRuleDao.getRuleByKey(key)

    suspend fun initializeDefaults() {
        categoryRuleDao.insertAll(CategoryRule.defaultRules())
    }
}
