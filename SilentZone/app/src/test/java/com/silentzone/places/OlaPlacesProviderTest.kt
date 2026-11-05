package com.silentzone.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.OlaPlacesProvider
import com.silentzone.data.places.PlaceCategories
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.Suggestion
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.cancellation.CancellationException

/**
 * Fixtures are real Ola responses (Bangalore, 2026-11-05), some trimmed to fewer predictions.
 * `ola_nearby_worship_kn.json` was fetched with `language=kn`; the app never sends that, but it is
 * the only live response that carried non-Latin names.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class OlaPlacesProviderTest {

    private fun fixture(name: String) = javaClass.getResource("/places/$name")!!.readText()

    private fun ok(name: String) = HttpResponse(200, fixture(name))

    private class FakeHttp(
        private val responses: MutableList<HttpResponse>,
        private val failure: Throwable? = null
    ) : HttpClient {
        val urls = mutableListOf<String>()
        val headers = mutableListOf<Map<String, String>>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            urls += url
            this.headers += headers
            failure?.let { throw it }
            return responses.removeAt(0)
        }

        override suspend fun postForm(
            url: String,
            form: Map<String, String>,
            headers: Map<String, String>
        ): HttpResponse = error("Ola is GET only")
    }

    private val center = GeoPoint(12.9716, 77.5946)
    private val worship = CategoryRule.CATEGORY_WORSHIP

    private fun provider(vararg r: HttpResponse, failure: Throwable? = null): Pair<OlaPlacesProvider, FakeHttp> {
        val http = FakeHttp(r.toMutableList(), failure)
        var n = 0
        return OlaPlacesProvider(http, "TEST", requestId = { "req-${++n}" }) to http
    }

    private suspend fun expectKind(kind: PlacesException.Kind, block: suspend () -> Unit) {
        try {
            block()
            fail("expected PlacesException($kind)")
        } catch (e: PlacesException) {
            assertEquals(kind, e.kind)
            assertFalse("exception text must not carry the key", e.toString().contains("TEST"))
        }
    }

    @Test
    fun requestsCarryKeyAndRequestId() = runTest {
        val (p, http) = provider(
            ok("ola_nearby_worship.json"),
            ok("ola_autocomplete.json"),
            ok("ola_details.json"),
            ok("ola_reverse.json")
        )
        p.nearby(center, 1500, worship)
        p.suggest("st mary", center)
        p.resolve(Suggestion("ola:ola-platform:5000213883645", "Shri Dharmaraya Swamy Temple", null, null, null))
        p.placeAt(GeoPoint(12.9837, 77.6046))

        assertEquals(4, http.urls.size)
        assertTrue(http.urls[0].startsWith("https://api.olamaps.io/places/v1/nearbysearch?"))
        assertTrue(http.urls[1].startsWith("https://api.olamaps.io/places/v1/autocomplete?"))
        assertTrue(http.urls[2].startsWith("https://api.olamaps.io/places/v1/details?"))
        assertTrue(http.urls[3].startsWith("https://api.olamaps.io/places/v1/reverse-geocode?"))
        http.urls.forEach { assertTrue(it, it.contains("api_key=TEST")) }
        assertEquals(listOf("req-1", "req-2", "req-3", "req-4"), http.headers.map { it["X-Request-Id"] })
    }

    @Test
    fun nearbySendsLocationRadiusAndTypes() = runTest {
        val (p, http) = provider(ok("ola_nearby_worship.json"))
        p.nearby(center, 1500, worship)
        val url = http.urls.single()
        assertTrue(url, url.contains("location=12.9716,77.5946"))
        assertTrue(url, url.contains("radius=1500"))
        // Without withCentroid Ola returns no coordinates; without limit it returns only 5.
        assertTrue(url, url.contains("withCentroid=true"))
        assertTrue(url, url.contains("limit=50"))
        val types = Regex("[?&]types=([^&]*)").find(url)!!.groupValues[1].split(",")
        val expected = PlaceCategories.olaTypes(worship)
        assertTrue(expected.isNotEmpty())
        expected.forEach { assertTrue("types has $it: $url", it in types) }
    }

    @Test
    fun nearbyParsesNameCoordinatesAndCategory() = runTest {
        val (p, _) = provider(ok("ola_nearby_worship.json"))
        val res = p.nearby(center, 1500, worship)
        assertEquals(6, res.size)
        assertTrue(res.all { it.name.isNotBlank() })
        assertTrue(res.all { it.category == worship })
        assertTrue(res.all { it.id.startsWith("ola:") })

        val temple = res.first { it.id == "ola:ola-platform:5000213883645" }
        assertEquals("Shri Dharmaraya Swamy Temple", temple.name)
        assertEquals(12.9655, temple.latitude, 1e-9)
        assertEquals(77.5834, temple.longitude, 1e-9)
        assertEquals("Hindu temple", temple.typeLabel)
        assertEquals("Nagarathpete, Bengaluru", temple.area)

        assertEquals("Church", res.first { it.name == "C.S.I Hudson Memorial Church" }.typeLabel)
        assertEquals("Mosque", res.first { it.name == "Sultan Shah Masjid" }.typeLabel)
        // Typed only place_of_worship by Ola.
        assertEquals(
            "Place of worship",
            res.first { it.name == "Shri Aadinath Jain Temple Shanthinagar Banglore" }.typeLabel
        )
        // Address ends "..., Tasker Town, Shivaji Nagar, Bengaluru, Karnataka" (no pin code).
        assertEquals("Shivaji Nagar, Bengaluru", res.first { it.name == "C.S.I St. Andrew's Church" }.area)
    }

    @Test
    fun nearbyDropsPredictionsWithoutCoordinates() = runTest {
        val json = JSONObject(fixture("ola_nearby_worship.json"))
        json.getJSONArray("predictions").getJSONObject(0).remove("geometry")
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val res = p.nearby(center, 1500, worship)
        assertEquals(5, res.size)
        assertTrue(res.none { it.id == "ola:ola-platform:5000213883645" })
    }

    @Test
    fun nearbyDropsOlaPlaceholderPoints() = runTest {
        // Live Bangalore responses park badly geocoded records on two fixed points near the city
        // centre (e.g. "ISKCON Temple", "Madhapur Ganesh Temple"), which would sort as nearest.
        val json = JSONObject(fixture("ola_nearby_worship.json"))
        val predictions = json.getJSONArray("predictions")
        predictions.getJSONObject(0).getJSONObject("geometry").getJSONObject("location")
            .put("lat", 12.9715).put("lng", 77.5945)
        predictions.getJSONObject(1).getJSONObject("geometry").getJSONObject("location")
            .put("lat", 12.971599).put("lng", 77.594563)
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val res = p.nearby(center, 1500, worship)
        assertEquals(4, res.size)
        assertTrue(res.none { it.id == "ola:ola-platform:5000213883645" || it.id == "ola:ola-platform:5000063668974" })
    }

    @Test
    fun placeholderPointsAreDroppedWithinThirtyMetres() = runTest {
        // Junk records sit a few metres off the placeholder, not exactly on it.
        val json = JSONObject(fixture("ola_nearby_worship.json"))
        val predictions = json.getJSONArray("predictions")
        predictions.getJSONObject(0).getJSONObject("geometry").getJSONObject("location")
            .put("lat", 12.97152).put("lng", 77.59448) // ~3 m from 12.9715,77.5945
        predictions.getJSONObject(1).getJSONObject("geometry").getJSONObject("location")
            .put("lat", 12.9724).put("lng", 77.5945) // ~100 m north of it
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val res = p.nearby(center, 1500, worship)
        assertEquals(5, res.size)
        assertTrue(res.none { it.id == "ola:ola-platform:5000213883645" })
        assertEquals(12.9724, res.first { it.id == "ola:ola-platform:5000063668974" }.latitude, 1e-9)
    }

    @Test
    fun namesAreEntityDecoded() = runTest {
        val nearbyJson = JSONObject(fixture("ola_nearby_worship.json"))
        nearbyJson.getJSONArray("predictions").getJSONObject(0).getJSONObject("structured_formatting")
            .put("main_text", "A &amp; B")
            .put("secondary_text", "1 Main Rd, Lavelle &amp; Co Road, Bengaluru, Karnataka, 560001, India")
        val autocompleteJson = JSONObject(fixture("ola_autocomplete.json"))
        autocompleteJson.getJSONArray("predictions").getJSONObject(0).getJSONObject("structured_formatting")
            .put("main_text", "A &amp; B")
            .put("secondary_text", "St. Mary&#39;s Road, Bengaluru")
        val reverseJson = JSONObject(fixture("ola_reverse.json"))
        reverseJson.getJSONArray("results").getJSONObject(0).put("name", "A &amp; B")
        val (p, _) = provider(
            HttpResponse(200, nearbyJson.toString()),
            HttpResponse(200, autocompleteJson.toString()),
            HttpResponse(200, reverseJson.toString())
        )

        val place = p.nearby(center, 1500, worship).first { it.id == "ola:ola-platform:5000213883645" }
        assertEquals("A & B", place.name)
        assertEquals("Lavelle & Co Road, Bengaluru", place.area)

        val suggestion = p.suggest("st mary", center).first()
        assertEquals("A & B", suggestion.primary)
        assertEquals("St. Mary's Road, Bengaluru", suggestion.secondary)

        assertEquals("A & B", p.placeAt(GeoPoint(12.9837, 77.6046))!!.name)
    }

    @Test
    fun suggestDropsPredictionsParkedOnPlaceholderPoints() = runTest {
        // A parked record would otherwise survive without coordinates and, by name, hide
        // Photon's correctly placed copy of the same venue.
        val json = JSONObject(fixture("ola_autocomplete.json"))
        val predictions = json.getJSONArray("predictions")
        predictions.getJSONObject(0).getJSONObject("geometry").getJSONObject("location")
            .put("lat", 12.97152).put("lng", 77.59448) // ~3 m from 12.9715,77.5945
        predictions.getJSONObject(1).remove("geometry") // no coordinates at all: still offered
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val s = p.suggest("st mary", center)
        assertEquals(4, s.size)
        assertTrue(s.none { it.id == "ola:ola-platform:5000221909285" })
        val unlocated = s.first { it.id == "ola:ola-platform:5000036260191" }
        assertNull(unlocated.latitude)
        assertNull(unlocated.longitude)
    }

    @Test
    fun areaDropsRepeatedPartsBeforePickingTheLastTwo() = runTest {
        val json = JSONObject(fixture("ola_nearby_worship.json"))
        json.getJSONArray("predictions").getJSONObject(0).getJSONObject("structured_formatting")
            .put("secondary_text", "12, MG Road, Shivajinagar, Bengaluru, Bengaluru, Karnataka, 560001, India")
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val place = p.nearby(center, 1500, worship).first { it.id == "ola:ola-platform:5000213883645" }
        assertEquals("Shivajinagar, Bengaluru", place.area)
    }

    @Test
    fun areasDropRepeatedPlaceNames() = runTest {
        val json = JSONObject(fixture("ola_nearby_worship.json"))
        json.getJSONArray("predictions").getJSONObject(0).getJSONObject("structured_formatting")
            .put("secondary_text", "41, Bowring Hospital Rd, Shivajinagar, Shivaji Nagar, Bengaluru, Karnataka, 560001, India")
        val (p, _) = provider(HttpResponse(200, json.toString()))
        val place = p.nearby(center, 1500, worship).first { it.id == "ola:ola-platform:5000213883645" }
        assertEquals("Shivajinagar, Bengaluru", place.area)
    }

    @Test
    fun zeroResultsIsEmpty() = runTest {
        val body = """{"predictions":[],"info_messages":[],"error_message":"","status":"zero_results"}"""
        val (p, _) = provider(HttpResponse(200, body))
        assertTrue(p.nearby(center, 1500, CategoryRule.CATEGORY_LIBRARY).isEmpty())
    }

    @Test
    fun olaKeepsUnicodeNames() = runTest {
        val (p, _) = provider(ok("ola_nearby_worship_kn.json"))
        val res = p.nearby(GeoPoint(12.9622, 77.5747), 3000, worship)
        assertTrue(res.any { it.name == "ಶ್ರೀ ದೊಡ್ಡ ಗಣಪತಿ ದೇವಸ್ಥಾನ" })
        assertTrue(res.any { it.name == "ಶ್ರೀ ಬಂಡೆ ಮಹಾಕಾಳಿ ದೇವಸ್ಥಾನ" })
    }

    @Test
    fun autocompleteParsesPrimarySecondary() = runTest {
        val (p, http) = provider(ok("ola_autocomplete.json"))
        val s = p.suggest("st mary", center)
        val url = http.urls.single()
        assertTrue(url, url.contains("input=st%20mary"))
        assertTrue(url, url.contains("location=12.9716,77.5946"))

        assertEquals(5, s.size)
        assertEquals("ola:ola-platform:5000221909285", s[0].id)
        assertEquals("St. Mary Crescent English School", s[0].primary)
        assertEquals("1576, Royal Meridian Layout, Begur, Bengaluru, Karnataka, 560076, India", s[0].secondary)
        assertEquals(12.8869, s[0].latitude!!, 1e-9)
        assertEquals(77.6218, s[0].longitude!!, 1e-9)
    }

    @Test
    fun suggestSkipsShortQueries() = runTest {
        val (p, http) = provider()
        assertTrue(p.suggest("s", center).isEmpty())
        assertTrue(p.suggest("  a  ", center).isEmpty())
        assertTrue(http.urls.isEmpty())
    }

    @Test
    fun resolveUsesDetailsWhenSuggestionLacksCoordinates() = runTest {
        val (p, http) = provider(ok("ola_details.json"))
        val place = p.resolve(
            Suggestion("ola:ola-platform:5000213883645", "Shri Dharmaraya Swamy Temple", null, null, null)
        )!!
        val url = http.urls.single()
        assertTrue(url, url.contains("place_id=ola-platform%3A5000213883645"))
        assertEquals("ola:ola-platform:5000213883645", place.id)
        assertEquals("Shri Dharmaraya Swamy Temple", place.name)
        assertEquals(12.9655, place.latitude, 1e-9)
        assertEquals(77.5834, place.longitude, 1e-9)
        assertEquals(worship, place.category)
        assertEquals("Hindu temple", place.typeLabel)
        assertEquals("Dodpete, Bengaluru", place.area)
    }

    @Test
    fun resolveWithCoordinatesNeedsNoRequest() = runTest {
        val (p, http) = provider(ok("ola_autocomplete.json"))
        val convent = p.suggest("st mary", center)[1]
        val place = p.resolve(convent)!!
        assertEquals(1, http.urls.size)
        assertEquals("St. Mary's Convent", place.name)
        assertEquals(12.961869, place.latitude, 1e-9)
        assertEquals(77.568748, place.longitude, 1e-9)
        assertEquals(CategoryRule.CATEGORY_COLLEGE, place.category)
        assertEquals("School", place.typeLabel)
        // Address ends "..., Chamrajpet, Bengaluru, Karnataka 560018".
        assertEquals("Chamrajpet, Bengaluru", place.area)
    }

    @Test
    fun resolveLeavesOtherProvidersSuggestionsToTheFallback() = runTest {
        val (p, http) = provider()
        expectKind(PlacesException.Kind.UNAVAILABLE) {
            p.resolve(Suggestion("osm:node/1", "Somewhere", null, 12.0, 77.0))
        }
        assertTrue(http.urls.isEmpty())
    }

    @Test
    fun placeAtUsesReverseGeocode() = runTest {
        val (p, http) = provider(ok("ola_reverse.json"))
        val place = p.placeAt(GeoPoint(12.9837, 77.6046))!!
        assertTrue(http.urls.single().contains("latlng=12.9837,77.6046"))
        assertEquals("ola:ola-platform:5000063364025", place.id)
        assertEquals("Karnataka Royal Candles", place.name)
        assertEquals(12.983832, place.latitude, 1e-9)
        assertEquals(77.604727, place.longitude, 1e-9)
        assertNull(place.category)
        assertEquals("Grocery or supermarket", place.typeLabel)
        assertEquals("Shivaji Nagar, Bengaluru", place.area)
    }

    @Test
    fun quotaIsQuota() = runTest {
        val (p, _) = provider(
            HttpResponse(429, """{"message":"Too Many Requests"}"""),
            HttpResponse(429, ""),
            HttpResponse(429, "")
        )
        expectKind(PlacesException.Kind.QUOTA) { p.nearby(center, 1500, worship) }
        expectKind(PlacesException.Kind.QUOTA) { p.suggest("st mary", center) }
        expectKind(PlacesException.Kind.QUOTA) { p.placeAt(center) }
    }

    @Test
    fun invalidKeyIsUnavailable() = runTest {
        val (p, _) = provider(
            HttpResponse(401, """{"message":"Unauthorized"}"""),
            HttpResponse(403, """{"message":"Forbidden"}""")
        )
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.nearby(center, 1500, worship) }
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.suggest("st mary", center) }
    }

    @Test
    fun serverErrorsAndRejectedTypesAreUnavailable() = runTest {
        val (p, _) = provider(
            HttpResponse(500, ""),
            HttpResponse(
                400,
                """{"predictions":[],"info_messages":[],"error_message":"temple is an invalid types parameter","status":"zero_results"}"""
            )
        )
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.nearby(center, 1500, worship) }
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.nearby(center, 1500, worship) }
    }

    @Test
    fun malformedBodyIsUnavailable() = runTest {
        val (p, _) = provider(HttpResponse(200, "<html>"), HttpResponse(200, "<html>"), HttpResponse(200, "<html>"))
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.nearby(center, 1500, worship) }
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.suggest("st mary", center) }
        expectKind(PlacesException.Kind.UNAVAILABLE) { p.placeAt(center) }
    }

    @Test
    fun offlinePropagates() = runTest {
        val (p, _) = provider(failure = PlacesException(PlacesException.Kind.OFFLINE, "no route"))
        expectKind(PlacesException.Kind.OFFLINE) { p.nearby(center, 1500, worship) }
    }

    @Test
    fun cancellationIsNotSwallowed() = runTest {
        val (p, _) = provider(failure = CancellationException("cancelled"))
        try {
            p.nearby(center, 1500, worship)
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            // expected
        }
    }
}
