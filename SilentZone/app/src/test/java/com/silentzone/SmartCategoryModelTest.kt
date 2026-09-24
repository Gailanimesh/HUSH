package com.silentzone

import android.media.AudioManager
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.places.DiscoveredPlace
import com.silentzone.data.places.PlaceDiscoveryService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCategoryModelTest {

    @Test
    fun testDefaultCategoryRules() {
        val rules = CategoryRule.defaultRules()
        assertEquals(7, rules.size)

        val worship = rules.find { it.categoryKey == CategoryRule.CATEGORY_WORSHIP }
        assertNotNull(worship)
        assertTrue(worship!!.isEnabled)
        assertEquals(AudioManager.RINGER_MODE_SILENT, worship.targetMode)

        val theater = rules.find { it.categoryKey == CategoryRule.CATEGORY_THEATER }
        assertNotNull(theater)
        assertTrue(theater!!.isEnabled)

        val office = rules.find { it.categoryKey == CategoryRule.CATEGORY_OFFICE }
        assertNotNull(office)
        assertTrue(office!!.isEnabled)

        val cafe = rules.find { it.categoryKey == CategoryRule.CATEGORY_CAFE }
        assertNotNull(cafe)

        val library = rules.find { it.categoryKey == CategoryRule.CATEGORY_LIBRARY }
        assertNotNull(library)

        val college = rules.find { it.categoryKey == CategoryRule.CATEGORY_COLLEGE }
        assertNotNull(college)

        val healthcare = rules.find { it.categoryKey == CategoryRule.CATEGORY_HEALTHCARE }
        assertNotNull(healthcare)
    }

    @Test
    fun testRegexPlaceClassification() {
        val service = PlaceDiscoveryService()

        val (worshipKey, worshipLabel) = service.classifyPlace("St. Mary's Catholic Church", "amenity", "place_of_worship", "")
        assertEquals(CategoryRule.CATEGORY_WORSHIP, worshipKey)
        assertEquals("Church", worshipLabel)

        val (cinemaKey, cinemaLabel) = service.classifyPlace("PVR Cinemas Theater Multiplex", "", "", "")
        assertEquals(CategoryRule.CATEGORY_THEATER, cinemaKey)
        assertEquals("Cinema", cinemaLabel)

        val (officeKey, officeLabel) = service.classifyPlace("WeWork Coworking & Meeting Center", "", "", "")
        assertEquals(CategoryRule.CATEGORY_OFFICE, officeKey)
        assertEquals("Meeting Area", officeLabel)

        val (cafeKey, cafeLabel) = service.classifyPlace("Starbucks Coffee Roasters", "", "", "")
        assertEquals(CategoryRule.CATEGORY_CAFE, cafeKey)
        assertEquals("Cafe", cafeLabel)

        val (libraryKey, libraryLabel) = service.classifyPlace("National Public Library & Archives", "", "", "")
        assertEquals(CategoryRule.CATEGORY_LIBRARY, libraryKey)
        assertEquals("Library", libraryLabel)

        val (universityKey, universityLabel) = service.classifyPlace("Stanford University Campus", "", "", "")
        assertEquals(CategoryRule.CATEGORY_COLLEGE, universityKey)
        assertEquals("University", universityLabel)

        val (hospitalKey, hospitalLabel) = service.classifyPlace("City General Hospital & Medical Centre", "", "", "")
        assertEquals(CategoryRule.CATEGORY_HEALTHCARE, hospitalKey)
        assertEquals("Healthcare / Hospital", hospitalLabel)
    }

    @Test
    fun testAutoDetectedSilenceZone() {
        val autoZone = SilenceZone(
            id = 50L,
            name = "St. Paul Cathedral",
            latitude = 40.7128,
            longitude = -74.0060,
            radius = 150f,
            dwellMinutes = 0,
            category = CategoryRule.CATEGORY_WORSHIP,
            isAutoDetected = true,
            targetMode = AudioManager.RINGER_MODE_SILENT
        )

        assertEquals("zone_50", autoZone.geofenceRequestId)
        assertEquals(CategoryRule.CATEGORY_WORSHIP, autoZone.category)
        assertTrue(autoZone.isAutoDetected)
        assertEquals(AudioManager.RINGER_MODE_SILENT, autoZone.targetMode)
    }

    @Test
    fun testDiscoveredPlaceModel() {
        val place = DiscoveredPlace(
            id = "osm_node_12345",
            name = "Cinepolis Theater",
            categoryKey = CategoryRule.CATEGORY_THEATER,
            categoryLabel = "Cinema / Theater",
            latitude = 12.9716,
            longitude = 77.5946,
            distanceMeters = 350,
            type = "cinema"
        )

        assertEquals("osm_node_12345", place.id)
        assertEquals("Cinepolis Theater", place.name)
        assertEquals(350, place.distanceMeters)

        val collegePlace = DiscoveredPlace(
            id = "osm_way_67890",
            name = "Engineering College Campus",
            categoryKey = CategoryRule.CATEGORY_COLLEGE,
            categoryLabel = "College / University",
            latitude = 12.9750,
            longitude = 77.5900,
            distanceMeters = 120,
            type = "college"
        )
        assertEquals(CategoryRule.CATEGORY_COLLEGE, collegePlace.categoryKey)
        assertEquals("Engineering College Campus", collegePlace.name)
        assertTrue(collegePlace.distanceMeters <= 150)
    }
}
