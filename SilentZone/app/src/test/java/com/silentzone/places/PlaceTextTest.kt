package com.silentzone.places

import com.silentzone.data.places.Place
import com.silentzone.data.places.PlaceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceTextTest {

    private fun place(name: String, lat: Double, lng: Double = 77.6400) =
        Place(id = name, name = name, category = null, typeLabel = "Place", area = null, latitude = lat, longitude = lng)

    // One metre of latitude, in degrees.
    private val metre = 1.0 / 111_195.0

    @Test
    fun decodesHtmlEntities() {
        assertEquals("Maison DU Brownie & Cheese Cake", PlaceText.decodeEntities("Maison DU Brownie &amp; Cheese Cake"))
        assertEquals("St. Mary's", PlaceText.decodeEntities("St. Mary&#39;s"))
        assertEquals("\"Quoted\"", PlaceText.decodeEntities("&quot;Quoted&quot;"))
        assertEquals("<b>", PlaceText.decodeEntities("&lt;b&gt;"))
        assertEquals("Rao's", PlaceText.decodeEntities("Rao&apos;s"))
        assertEquals("Rao's", PlaceText.decodeEntities("Rao&#x27;s"))
        assertEquals("Plain text, unchanged", PlaceText.decodeEntities("Plain text, unchanged"))
        // Unknown or malformed entities are left alone; a bare ampersand too.
        assertEquals("A &bogus; B & C &#xZZ;", PlaceText.decodeEntities("A &bogus; B & C &#xZZ;"))
    }

    @Test
    fun cleanAreaRemovesRepeatedPlaceNames() {
        assertEquals("Shivajinagar, Bengaluru", PlaceText.cleanArea("Shivajinagar, Shivaji Nagar, Bengaluru"))
        assertEquals("Ashok Nagar, Bengaluru", PlaceText.cleanArea("Ashok Nagar, Bengaluru"))
        assertEquals("Bengaluru", PlaceText.cleanArea("Bengaluru, bengaluru"))
        assertNull(PlaceText.cleanArea(null))
        assertNull(PlaceText.cleanArea(" , "))
    }

    @Test
    fun sameVenueMatchesNameVariantsAtTheSameSpot() {
        val lat = 12.9784
        val ltd = "Maison DU Brownie & Cheese Cake Pvt Ltd"
        val and = "Maison DU Brownie And Cheese Cake"
        assertTrue(PlaceText.sameVenue(place(ltd, lat), place(and, lat + 10 * metre)))
        assertFalse(PlaceText.sameVenue(place(ltd, lat), place(and, lat + 60 * metre)))
        assertFalse(PlaceText.sameVenue(place("Chaayos", lat), place("Neon Market", lat + 5 * metre)))
    }

    @Test
    fun sameVenueNeedsMostWordsInCommon() {
        val lat = 12.9784
        // {cafe, coffee, day} vs {cafe, coffee, day, express}: 3 of 4 shared.
        assertTrue(PlaceText.sameVenue(place("Cafe Coffee Day", lat), place("Cafe Coffee Day Express", lat)))
        // {sbi, atm} vs {atm}: 1 of 2 shared.
        assertFalse(PlaceText.sameVenue(place("SBI ATM", lat), place("ATM", lat)))
        // Names made only of dropped words never match.
        assertFalse(PlaceText.sameVenue(place("The", lat), place("The Pvt Ltd", lat)))
    }
}
