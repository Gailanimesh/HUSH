package com.silentzone.data.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.repository.CategoryRuleRepository

/** Supplies the settings a new place starts with for its kind, and the kinds Nearby searches for. */
class SmartCategoryManager(
    private val categoryRuleRepository: CategoryRuleRepository
) {

    /** Radius, delay and sound mode a new zone for this kind of place should start with. */
    suspend fun defaultsFor(categoryKey: String?): CategoryRule? {
        if (categoryKey == null) return null
        return categoryRuleRepository.getRuleByKey(categoryKey)
            ?: CategoryRule.defaultRules().firstOrNull { it.categoryKey == categoryKey }
    }

    companion object {
        val ALL_CATEGORIES = setOf(
            CategoryRule.CATEGORY_WORSHIP,
            CategoryRule.CATEGORY_THEATER,
            CategoryRule.CATEGORY_OFFICE,
            CategoryRule.CATEGORY_CAFE,
            CategoryRule.CATEGORY_LIBRARY,
            CategoryRule.CATEGORY_COLLEGE,
            CategoryRule.CATEGORY_HEALTHCARE
        )
    }
}
