package com.silentzone.data.places

import android.content.Context
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.repository.CategoryRuleRepository

/** Finds quiet-place candidates around the user and supplies per-category defaults. */
class SmartCategoryManager(
    private val categoryRuleRepository: CategoryRuleRepository,
    private val placeDiscoveryService: PlaceDiscoveryService
) {

    suspend fun discoverPlaces(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        selectedCategories: Set<String>,
        context: Context
    ): List<DiscoveredPlace> {
        val categories = selectedCategories.ifEmpty { ALL_CATEGORIES }
        return placeDiscoveryService.discoverNearbyQuietPlaces(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters,
            enabledCategories = categories,
            context = context
        ).filterNot { DeletedPlacesStore.isPlaceDeleted(context, it.name, it.latitude, it.longitude) }
    }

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
