package com.silentzone.data.places

import android.content.Context
import android.location.Location
import android.util.Log
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.repository.CategoryRuleRepository
import com.silentzone.data.repository.SilenceZoneRepository
import com.silentzone.sound.ZoneSoundMode

class SmartCategoryManager(
    private val categoryRuleRepository: CategoryRuleRepository,
    private val silenceZoneRepository: SilenceZoneRepository,
    private val placeDiscoveryService: PlaceDiscoveryService
) {

    companion object {
        private const val TAG = "SmartCategoryManager"
    }

    suspend fun discoverPlaces(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = 1500,
        selectedCategories: Set<String>? = null,
        context: Context? = null
    ): List<DiscoveredPlace> {
        val enabledKeys = if (!selectedCategories.isNullOrEmpty()) {
            selectedCategories
        } else {
            val rules = categoryRuleRepository.getEnabledRules()
            if (rules.isEmpty()) {
                categoryRuleRepository.initializeDefaults()
                val reloaded = categoryRuleRepository.getEnabledRules()
                if (reloaded.isEmpty()) {
                    setOf(
                        CategoryRule.CATEGORY_WORSHIP,
                        CategoryRule.CATEGORY_THEATER,
                        CategoryRule.CATEGORY_OFFICE,
                        CategoryRule.CATEGORY_CAFE,
                        CategoryRule.CATEGORY_LIBRARY,
                        CategoryRule.CATEGORY_COLLEGE,
                        CategoryRule.CATEGORY_HEALTHCARE
                    )
                } else {
                    reloaded.map { it.categoryKey }.toSet()
                }
            } else {
                rules.map { it.categoryKey }.toSet()
            }
        }

        val rawPlaces = placeDiscoveryService.discoverNearbyQuietPlaces(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters,
            enabledCategories = enabledKeys,
            context = context
        )

        return if (context != null) {
            rawPlaces.filter { !DeletedPlacesStore.isPlaceDeleted(context, it.name, it.latitude, it.longitude) }
        } else {
            rawPlaces
        }
    }

    data class ActiveAutoPlaceMatch(
        val place: DiscoveredPlace,
        val rule: CategoryRule
    )

    /**
     * Evaluates dynamically whether the user is currently inside a quiet institution matching an active category rule
     * (e.g. entered their college campus or a church).
     *
     * Purely dynamic & in-memory: DOES NOT insert into silence_zones database, preserving manual silence zones.
     */
    suspend fun findMatchingAutoPlaceAtLocation(
        latitude: Double,
        longitude: Double,
        context: Context? = null
    ): ActiveAutoPlaceMatch? {
        val rules = categoryRuleRepository.getEnabledRules()
        if (rules.isEmpty()) return null

        val enabledKeys = rules.map { it.categoryKey }.toSet()
        val rulesMap = rules.associateBy { it.categoryKey }

        val nearbyPlaces = placeDiscoveryService.discoverNearbyQuietPlaces(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = 1000,
            enabledCategories = enabledKeys,
            context = context
        )

        for (place in nearbyPlaces) {
            val rule = rulesMap[place.categoryKey] ?: continue
            val allowedRadius = rule.defaultRadius

            // Check if user is within the institution's radius
            if (place.distanceMeters <= allowedRadius) {
                // Check if user previously deleted this place
                if (context != null && DeletedPlacesStore.isPlaceDeleted(context, place.name, place.latitude, place.longitude)) {
                    Log.d(TAG, "Skipping auto-protect for user-deleted place: ${place.name}")
                    continue
                }

                Log.i(TAG, "Dynamic auto-match in range of quiet institution: ${place.name} (${place.categoryLabel})")
                return ActiveAutoPlaceMatch(place, rule)
            }
        }

        return null
    }

    /**
     * Auto-enrolls a list of discovered institutions into Silence Zones with geofencing.
     * Prevents duplicate registrations by checking proximity to existing zones and respects user deletions.
     */
    suspend fun enrollPlaces(places: List<DiscoveredPlace>, context: Context? = null): Int {
        val existingZones = silenceZoneRepository.getActiveZones()
        val rulesMap = categoryRuleRepository.getEnabledRules().associateBy { it.categoryKey }

        var enrolledCount = 0

        for (place in places) {
            // Respect user deletions
            if (context != null && DeletedPlacesStore.isPlaceDeleted(context, place.name, place.latitude, place.longitude)) {
                Log.d(TAG, "Skipping auto-enroll for user-deleted place: ${place.name}")
                continue
            }

            // Check if already registered within 75m
            val isDuplicate = existingZones.any { zone ->
                val dist = FloatArray(1)
                Location.distanceBetween(
                    zone.latitude, zone.longitude,
                    place.latitude, place.longitude,
                    dist
                )
                dist[0] < 75f || zone.name.equals(place.name, ignoreCase = true)
            }

            if (!isDuplicate) {
                val rule = rulesMap[place.categoryKey]
                val targetMode = rule?.targetMode ?: ZoneSoundMode.VIBRATE
                val radius = rule?.defaultRadius ?: 150f
                val dwell = rule?.defaultDwell ?: 0

                val newZone = SilenceZone(
                    name = place.name,
                    latitude = place.latitude,
                    longitude = place.longitude,
                    radius = radius,
                    dwellMinutes = dwell,
                    isActive = true,
                    targetMode = targetMode,
                    category = place.categoryKey,
                    isAutoDetected = true
                )

                silenceZoneRepository.insertZone(newZone)
                enrolledCount++
                Log.d(TAG, "Auto-enrolled quiet place: ${place.name} (${place.categoryLabel})")
            }
        }
        return enrolledCount
    }
}
