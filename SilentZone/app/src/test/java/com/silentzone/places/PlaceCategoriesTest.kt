package com.silentzone.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.PlaceCategories
import com.silentzone.data.places.PlaceCategories.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceCategoriesTest {

    @Test
    fun everyHushCategoryHasOsmSelectorsAndOlaTypes() {
        listOf(
            CategoryRule.CATEGORY_WORSHIP,
            CategoryRule.CATEGORY_THEATER,
            CategoryRule.CATEGORY_LIBRARY,
            CategoryRule.CATEGORY_OFFICE,
            CategoryRule.CATEGORY_COLLEGE,
            CategoryRule.CATEGORY_HEALTHCARE,
            CategoryRule.CATEGORY_CAFE
        ).forEach {
            assertTrue("osm selectors for $it", PlaceCategories.osmSelectors(it).isNotEmpty())
            assertTrue("ola types for $it", PlaceCategories.olaTypes(it).isNotEmpty())
        }
    }

    @Test
    fun osmTagsMapToCategories() {
        val worship = CategoryRule.CATEGORY_WORSHIP
        assertEquals(
            Match(worship, "Hindu temple"),
            PlaceCategories.fromOsmTags(mapOf("amenity" to "place_of_worship", "religion" to "hindu"))
        )
        assertEquals(
            Match(worship, "Church"),
            PlaceCategories.fromOsmTags(mapOf("amenity" to "place_of_worship", "religion" to "christian"))
        )
        assertEquals(
            Match(worship, "Mosque"),
            PlaceCategories.fromOsmTags(mapOf("amenity" to "place_of_worship", "religion" to "muslim"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_THEATER, "Cinema"),
            PlaceCategories.fromOsmTags(mapOf("amenity" to "cinema"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_OFFICE, "Office"),
            PlaceCategories.fromOsmTags(mapOf("office" to "company"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_CAFE, "Café"),
            PlaceCategories.fromOsmTags(mapOf("amenity" to "cafe"))
        )
    }

    @Test
    fun roadsAndUnknownTagsMapToNull() {
        assertNull(PlaceCategories.fromOsmTags(mapOf("highway" to "residential")))
        assertNull(PlaceCategories.fromOsmTags(mapOf("building" to "church")))
    }

    @Test
    fun olaTypesMapToCategories() {
        assertEquals(
            Match(CategoryRule.CATEGORY_WORSHIP, "Hindu temple"),
            PlaceCategories.fromOlaTypes(listOf("point_of_interest", "hindu_temple"))
        )
        assertEquals(
            CategoryRule.CATEGORY_THEATER,
            PlaceCategories.fromOlaTypes(listOf("movie_theater"))?.category
        )
        assertNull(PlaceCategories.fromOlaTypes(listOf("route")))
    }

    // Type lists as Ola actually returns them (live responses, 2026-11-05).
    @Test
    fun olaPrefersTheMostSpecificType() {
        assertEquals(
            Match(CategoryRule.CATEGORY_WORSHIP, "Hindu temple"),
            PlaceCategories.fromOlaTypes(listOf("place_of_worship", "hindu_temple"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_WORSHIP, "Place of worship"),
            PlaceCategories.fromOlaTypes(listOf("place_of_worship"))
        )
        // Ola tags clinics and doctors' practices doctor+health+hospital; real hospitals only hospital.
        assertEquals(
            Match(CategoryRule.CATEGORY_HEALTHCARE, "Clinic"),
            PlaceCategories.fromOlaTypes(listOf("doctor", "health", "hospital"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_HEALTHCARE, "Hospital"),
            PlaceCategories.fromOlaTypes(listOf("hospital"))
        )
        assertEquals(
            Match(CategoryRule.CATEGORY_COLLEGE, "School"),
            PlaceCategories.fromOlaTypes(listOf("school", "premise", "primary_school"))
        )
        assertEquals(CategoryRule.CATEGORY_CAFE, PlaceCategories.fromOlaTypes(listOf("cafe", "restaurant"))?.category)
        // Ola files office buildings and coworking spaces (WeWork, Awfis) under real_estate_agency.
        assertEquals(CategoryRule.CATEGORY_OFFICE, PlaceCategories.fromOlaTypes(listOf("real_estate_agency"))?.category)
    }

    @Test
    fun olaMatchCanBeLimitedToOneCategory() {
        assertEquals(
            Match(CategoryRule.CATEGORY_WORSHIP, "Church"),
            PlaceCategories.fromOlaTypes(listOf("school", "church"), within = CategoryRule.CATEGORY_WORSHIP)
        )
        assertNull(PlaceCategories.fromOlaTypes(listOf("place_of_worship"), within = CategoryRule.CATEGORY_CAFE))
    }

    @Test
    fun olaTypesAreOnlyOnesOlaAccepts() {
        // Types Ola's nearbysearch answered 200 for on 2026-11-05. A single type outside this set
        // fails the whole request with HTTP 400 "<type> is an invalid types parameter" (seen for
        // corporate_office, coworking_space, office, college, clinic, theatre, cinema, temple...).
        val accepted = setOf(
            "place_of_worship", "hindu_temple", "church", "mosque", "synagogue",
            "movie_theater", "library",
            "real_estate_agency", "local_government_office", "embassy", "lawyer", "insurance_agency",
            "finance", "accounting", "bank", "city_hall", "courthouse",
            "university", "school", "primary_school", "secondary_school",
            "hospital", "doctor", "dentist", "health",
            "cafe", "bakery"
        )
        listOf(
            CategoryRule.CATEGORY_WORSHIP,
            CategoryRule.CATEGORY_THEATER,
            CategoryRule.CATEGORY_LIBRARY,
            CategoryRule.CATEGORY_OFFICE,
            CategoryRule.CATEGORY_COLLEGE,
            CategoryRule.CATEGORY_HEALTHCARE,
            CategoryRule.CATEGORY_CAFE
        ).forEach { category ->
            val types = PlaceCategories.olaTypes(category)
            assertTrue(category, types.isNotEmpty())
            assertTrue("$category: $types", accepted.containsAll(types))
            // Every queried type must map back to the category it was queried for.
            types.forEach { assertEquals(category, PlaceCategories.fromOlaTypes(listOf(it))?.category) }
        }
        assertEquals(listOf("movie_theater"), PlaceCategories.olaTypes(CategoryRule.CATEGORY_THEATER))
    }
}
