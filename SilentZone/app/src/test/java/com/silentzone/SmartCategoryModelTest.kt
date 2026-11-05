package com.silentzone

import android.media.AudioManager
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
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
}
