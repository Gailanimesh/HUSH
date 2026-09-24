package com.silentzone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeofenceIdParsingTest {

    @Test
    fun testZoneRequestIdParsing() {
        val requestId = "zone_123"
        assertTrue(requestId.startsWith("zone_"))
        val id = requestId.removePrefix("zone_").toLongOrNull()
        assertEquals(123L, id)
    }

    @Test
    fun testAlarmRequestIdParsing() {
        val requestId = "alarm_456"
        assertTrue(requestId.startsWith("alarm_"))
        val id = requestId.removePrefix("alarm_").toLongOrNull()
        assertEquals(456L, id)
    }

    @Test
    fun testInvalidRequestIdParsing() {
        val invalidId = "invalid_xyz"
        val id = invalidId.removePrefix("zone_").toLongOrNull()
        assertNull(id)
    }
}
