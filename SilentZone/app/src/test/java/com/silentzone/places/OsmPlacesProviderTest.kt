package com.silentzone.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.OsmPlacesProvider
import com.silentzone.data.places.PlacesException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class OsmPlacesProviderTest {

    private fun fixture(name: String) = javaClass.getResource("/places/$name")!!.readText()

    private class FakeHttp(
        private val responses: MutableList<HttpResponse>,
        private val failure: Throwable? = null
    ) : HttpClient {
        val urls = mutableListOf<String>()
        val forms = mutableListOf<Map<String, String>>()
        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            urls += url
            failure?.let { throw it }
            return responses.removeAt(0)
        }
        override suspend fun postForm(
            url: String,
            form: Map<String, String>,
            headers: Map<String, String>
        ): HttpResponse {
            urls += url
            forms += form
            failure?.let { throw it }
            return responses.removeAt(0)
        }
    }

    private val center = GeoPoint(12.9716, 77.5946)

    private fun provider(vararg r: HttpResponse): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(r.toMutableList())
        return OsmPlacesProvider(http, listOf("https://m1", "https://m2")) to http
    }

    @Test
    fun nearbyBuildsOneQueryWithCategoryTagsAndRadius() = runTest {
        val (p, http) = provider(HttpResponse(200, fixture("overpass_worship.json")))
        p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        val q = http.forms.single().getValue("data")
        assertTrue(q.contains("[timeout:25]"))
        assertTrue(q.contains("[\"amenity\"=\"place_of_worship\"](around:1500,12.9716,77.5946)"))
        assertTrue(q.contains("out center tags;"))
        assertFalse(Regex("""out\s+\d""").containsMatchIn(q))
    }

    @Test
    fun unnamedElementsDroppedAndUnicodeKept() = runTest {
        val (p, _) = provider(HttpResponse(200, fixture("overpass_worship.json")))
        val res = p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        assertTrue(res.all { it.name.isNotBlank() })
        assertTrue(res.any { it.name == "ಶ್ರೀ ಗಣೇಶ ದೇವಸ್ಥಾನ" })
        assertEquals(3, res.size)
    }

    @Test
    fun resultsCarryCategoryAndTypeLabelFromTags() = runTest {
        val (p, _) = provider(HttpResponse(200, fixture("overpass_worship.json")))
        val res = p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        assertTrue(res.all { it.category == CategoryRule.CATEGORY_WORSHIP })
        val hindu = res.first { it.id == "osm:node/123" }
        assertEquals("Hindu temple", hindu.typeLabel)
        assertEquals("Shivajinagar", hindu.area)
        val way = res.first { it.id == "osm:way/456" }
        assertEquals(12.9750, way.latitude, 1e-9)
        assertEquals("Bengaluru", way.area)
    }

    @Test
    fun remarkWithoutElementsTriesNextMirror() = runTest {
        val (p, http) = provider(
            HttpResponse(200, fixture("overpass_remark.json")),
            HttpResponse(200, fixture("overpass_worship.json"))
        )
        val res = p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        assertEquals(listOf("https://m1", "https://m2"), http.urls)
        assertEquals(3, res.size)
    }

    @Test
    fun allMirrorsFailingThrowsUnavailable() = runTest {
        val (p, _) = provider(HttpResponse(504, ""), HttpResponse(504, ""))
        try {
            p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.UNAVAILABLE, e.kind)
        }
    }

    @Test
    fun suggestBiasesToNearAndParsesPhoton() = runTest {
        val (p, http) = provider(HttpResponse(200, fixture("photon_search.json")))
        val res = p.suggest("st mary", center)
        assertTrue(http.urls.single().contains("lat=12.9716&lon=77.5946&limit=8"))
        assertEquals(2, res.size)
        val first = res.first()
        assertNotNull(first.latitude)
        assertNotNull(first.longitude)
        assertEquals("St. Mary's Basilica", first.primary)
        assertEquals("Shivajinagar, Bengaluru", first.secondary)
    }

    @Test
    fun suggestSkipsNetworkForShortQuery() = runTest {
        val (p, http) = provider()
        assertTrue(p.suggest(" a ", null).isEmpty())
        assertTrue(http.urls.isEmpty())
    }

    private fun failing(t: Throwable): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(mutableListOf(), t)
        return OsmPlacesProvider(http, listOf("https://m1", "https://m2")) to http
    }

    private suspend fun kindOf(block: suspend () -> Unit): PlacesException.Kind {
        try {
            block()
        } catch (e: PlacesException) {
            return e.kind
        }
        fail("expected PlacesException")
        throw IllegalStateException()
    }

    @Test
    fun all429MirrorsThrowQuota() = runTest {
        val (p, _) = provider(HttpResponse(429, ""), HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun mixed429And504ThrowQuota() = runTest {
        val (p, _) = provider(HttpResponse(504, ""), HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun offlineOnFirstMirrorPropagatesWithoutTryingSecond() = runTest {
        val (p, http) = failing(PlacesException(PlacesException.Kind.OFFLINE, "offline"))
        assertEquals(PlacesException.Kind.OFFLINE, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
        assertEquals(1, http.urls.size)
    }

    @Test
    fun malformedOverpassBodyOnAllMirrorsThrowsUnavailable() = runTest {
        val (p, _) = provider(HttpResponse(200, "<html>nope"), HttpResponse(200, "{bad"))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun photonNon2xxMapsToUnavailableAnd429ToQuota() = runTest {
        val (p500, _) = provider(HttpResponse(503, ""))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p500.suggest("st mary", null) })
        val (p429, _) = provider(HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { p429.suggest("st mary", null) })
        val (r429, _) = provider(HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { r429.placeAt(center) })
    }

    @Test
    fun malformedPhotonBodyThrowsUnavailable() = runTest {
        val (p, _) = provider(HttpResponse(200, "not json"))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.suggest("st mary", null) })
    }

    @Test
    fun cancellationEscapesUnchanged() = runTest {
        val ce = kotlinx.coroutines.CancellationException("cancelled")
        val (p, _) = failing(ce)
        try {
            p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
            fail("expected cancellation")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertTrue(e === ce)
        }
        try {
            p.suggest("st mary", null)
            fail("expected cancellation")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertTrue(e === ce)
        }
    }

    @Test
    fun resolveUsesHumanisedOsmValueFromLatestSuggest() = runTest {
        val (p, _) = provider(HttpResponse(200, fixture("photon_search.json")))
        val first = p.suggest("st mary", center).first()
        val place = p.resolve(first)
        assertEquals("Place of worship", place?.typeLabel)
        assertEquals(first.primary, place?.name)
    }

    @Test
    fun placeAtUsesPhotonReverse() = runTest {
        val (p, http) = provider(HttpResponse(200, fixture("photon_reverse.json")))
        val place = p.placeAt(GeoPoint(12.9837, 77.6046))
        assertTrue(http.urls.single().contains("/reverse?lat=12.9837&lon=77.6046"))
        assertEquals("Blue Tokai", place?.name)
    }
}
