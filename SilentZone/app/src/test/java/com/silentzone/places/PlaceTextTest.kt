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

    // Real records from Kodakara, Kerala, where each school is mapped twice.
    private fun kodakara(name: String, lat: Double, lng: Double) =
        Place(id = name, name = name, category = null, typeLabel = "School", area = null, latitude = lat, longitude = lng)

    @Test
    fun anAbbreviatedNameIsTheSameSchool() {
        assertTrue(
            PlaceText.looselySameVenue(
                kodakara("GHSS KODAKARA", 10.37308, 76.30709),
                kodakara("Govt. Higher Secondary School Kodakara", 10.37276, 76.30698)
            )
        )
        assertTrue(
            PlaceText.looselySameVenue(
                kodakara("Govt. National Boys High School, Kodakara", 10.37382, 76.30728),
                kodakara("GNBHS KODAKARA", 10.37392, 76.30763)
            )
        )
    }

    @Test
    fun mostOfAShortNameInALongOneIsTheSameSchool() {
        assertTrue(
            PlaceText.looselySameVenue(
                kodakara("St Donbosco Girls Kodakara", 10.37243, 76.30413),
                kodakara("St Donbosco Girls High School", 10.37246, 76.30405)
            )
        )
    }

    @Test
    fun neighbouringSchoolsWithOnlyTheTownInCommonStayApart() {
        // Two metres apart, but a lower primary school and a high school.
        assertFalse(
            PlaceText.looselySameVenue(
                kodakara("GLPS KODAKARA", 10.37220, 76.30706),
                kodakara("Kodakara Govt.HS School", 10.37221, 76.30709)
            )
        )
        assertFalse(
            PlaceText.looselySameVenue(
                kodakara("GHSS KODAKARA", 10.37308, 76.30709),
                kodakara("GNBHS KODAKARA", 10.37392, 76.30763)
            )
        )
        // The same abbreviation far apart is another school.
        assertFalse(
            PlaceText.looselySameVenue(
                kodakara("GHSS KODAKARA", 10.37308, 76.30709),
                kodakara("Govt. Higher Secondary School Kodakara", 10.38308, 76.30709)
            )
        )
    }
}
