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
}
