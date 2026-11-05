package com.silentzone.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.OsmPlacesProvider
import com.silentzone.data.places.PlaceCategories
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.SmartCategoryManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class OsmPlacesProviderTest {

    private fun fixture(name: String) = javaClass.getResource("/places/$name")!!.readText()

    private class FakeHttp(
        private val responses: MutableList<HttpResponse>,
        private val failure: Throwable? = null,
        private val latencyMs: Long = 0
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
            if (latencyMs > 0) delay(latencyMs)
            failure?.let { throw it }
            return responses.removeAt(0)
        }
    }

    private val center = GeoPoint(12.9716, 77.5946)

    private fun provider(vararg r: HttpResponse): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(r.toMutableList())
        return OsmPlacesProvider(http, listOf("https://m1", "https://m2")) to http
    }

    /** One element per category: a temple, a cinema and a café. */
    private val mixed = """{"elements":[
        {"type":"node","id":1,"lat":12.9721,"lon":77.5950,"tags":{"amenity":"place_of_worship","religion":"hindu","name":"Sri Ganesha Temple"}},
        {"type":"node","id":2,"lat":12.9731,"lon":77.5960,"tags":{"amenity":"cinema","name":"Rex Cinema"}},
        {"type":"node","id":3,"lat":12.9741,"lon":77.5970,"tags":{"amenity":"cafe","name":"Corner Cafe"}}
    ]}"""

    private val worship = CategoryRule.CATEGORY_WORSHIP
    private val theater = CategoryRule.CATEGORY_THEATER
    private val cafe = CategoryRule.CATEGORY_CAFE

    @Test
    fun nearbyBuildsOneQueryWithCategoryTagsAndRadius() = runTest {
        val (p, http) = provider(HttpResponse(200, fixture("overpass_worship.json")))
        p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        val q = http.forms.single().getValue("data")
        assertTrue(q.contains("[timeout:55]"))
        assertTrue(q.contains("[\"amenity\"=\"place_of_worship\"](around:1500,12.9716,77.5946)"))
        assertTrue(q.contains("out center tags;"))
        assertFalse(Regex("""out\s+\d""").containsMatchIn(q))
    }

    @Test
    fun allCategoriesShareOneOverpassQuery() = runTest {
        val (p, http) = provider(HttpResponse(200, mixed))
        val temples = p.nearby(center, 1500, worship)
        val cinemas = p.nearby(center, 1500, theater)

        val q = http.forms.single().getValue("data")
        for (category in SmartCategoryManager.ALL_CATEGORIES) {
            val selectors = PlaceCategories.osmSelectors(category)
            assertTrue(category, selectors.isNotEmpty())
            selectors.forEach { assertTrue("$category: $it", q.contains("$it(around:1500,12.9716,77.5946)")) }
        }
        assertEquals(listOf("osm:node/1"), temples.map { it.id })
        assertEquals(listOf("osm:node/2"), cinemas.map { it.id })
    }

    @Test
    fun concurrentCategoriesWaitForTheSameQuery() = runTest {
        val http = FakeHttp(mutableListOf(HttpResponse(200, mixed)), latencyMs = 1_000)
        val p = OsmPlacesProvider(http, listOf("https://m1", "https://m2"))
        val results = listOf(worship, theater, cafe)
            .map { category -> async { p.nearby(center, 1500, category) } }
            .awaitAll()
        assertEquals(1, http.forms.size)
        assertEquals(
            listOf(listOf("osm:node/1"), listOf("osm:node/2"), listOf("osm:node/3")),
            results.map { list -> list.map { it.id } }
        )
    }

    @Test
    fun mirrorOrderAndTimeout() = runTest {
        val http = FakeHttp(mutableListOf(HttpResponse(504, ""), HttpResponse(200, fixture("overpass_worship.json"))))
        OsmPlacesProvider(http).nearby(center, 1500, worship)
        assertEquals(
            listOf(
                "https://overpass-api.de/api/interpreter",
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
            ),
            http.urls
        )
        http.forms.forEach { assertTrue(it.getValue("data").contains("[timeout:55]")) }
    }

    @Test
    fun sharedResultsExpireAfterTwoMinutes() = runTest {
        var clock = 1_000_000L
        val http = FakeHttp(mutableListOf(HttpResponse(200, mixed), HttpResponse(200, mixed)))
        val p = OsmPlacesProvider(http, listOf("https://m1", "https://m2"), now = { clock })
        p.nearby(center, 1500, worship)
        clock += 119_999
        p.nearby(center, 1500, theater)
        assertEquals(1, http.forms.size)
        clock += 1
        assertEquals(listOf("osm:node/3"), p.nearby(center, 1500, cafe).map { it.id })
        assertEquals(2, http.forms.size)
    }

    @Test
    fun cacheKeyIsTheCentreToFourDecimalsAndTheRadius() = runTest {
        val (p, http) = provider(HttpResponse(200, mixed), HttpResponse(200, mixed))
        p.nearby(GeoPoint(12.97161, 77.59459), 1500, worship)
        p.nearby(GeoPoint(12.97164, 77.59461), 1500, theater)
        assertEquals(1, http.forms.size)
        assertTrue(http.forms[0].getValue("data").contains("(around:1500,12.9716,77.5946)"))
        p.nearby(GeoPoint(12.97164, 77.59461), 3000, theater)
        assertEquals(2, http.forms.size)
    }

    @Test
    fun failedQueriesAreNotCached() = runTest {
        val (p, http) = provider(HttpResponse(504, ""), HttpResponse(504, ""), HttpResponse(200, mixed))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.nearby(center, 1500, worship) })
        assertEquals(listOf("osm:node/1"), p.nearby(center, 1500, worship).map { it.id })
        assertEquals(3, http.forms.size)
    }

    @Test
    fun aCancelledCallerDoesNotFailTheCallersWaitingWithIt() = runTest {
        val http = FakeHttp(mutableListOf(HttpResponse(200, mixed)), latencyMs = 1_000)
        val p = OsmPlacesProvider(http, listOf("https://m1", "https://m2"))
        val first = launch { p.nearby(center, 1500, worship) }
        runCurrent()
        val second = async { p.nearby(center, 1500, theater) }
        runCurrent()
        // The second caller joined the first one's request rather than sending its own.
        assertEquals(1, http.forms.size)
        first.cancel()
        assertEquals(listOf("osm:node/2"), second.await().map { it.id })
        assertEquals(2, http.forms.size)
    }

    @Test
    fun waitersShareTheOwnersFailure() = runTest {
        val http = FakeHttp(mutableListOf(HttpResponse(504, "")), latencyMs = 1_000)
        val p = OsmPlacesProvider(http, listOf("https://m1"))
        val failures = listOf(worship, theater, cafe)
            .map { category -> async { runCatching { p.nearby(center, 1500, category) }.exceptionOrNull() } }
            .awaitAll()
        assertEquals(1, http.forms.size)
        val first = failures[0] as PlacesException
        assertEquals(PlacesException.Kind.UNAVAILABLE, first.kind)
        failures.forEach { assertSame(first, it) }
    }

    @Test
    fun photonAndOverpassUseTheirOwnClients() = runTest {
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val photon = FakeHttp(
            mutableListOf(HttpResponse(200, fixture("photon_search.json")), HttpResponse(200, fixture("photon_reverse.json")))
        )
        val p = OsmPlacesProvider(overpass, listOf("https://m1"), photonHttp = photon)
        p.nearby(center, 1500, worship)
        p.suggest("st mary", center)
        p.placeAt(center)
        assertEquals(listOf("https://m1"), overpass.urls)
        assertEquals(2, photon.urls.size)
        assertTrue(photon.urls.all { it.startsWith("https://photon.komoot.io/") })
    }

    @Test
    fun cacheClockCountsDeepSleep() = runTest {
        // The default clock must keep running while the phone sleeps, or a result from hours ago
        // would still count as two minutes old.
        val (p, http) = provider(HttpResponse(200, mixed), HttpResponse(200, mixed))
        p.nearby(center, 1500, worship)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(3))
        p.nearby(center, 1500, theater)
        assertEquals(2, http.forms.size)
    }

    @Test
    fun categoriesWithoutSelectorsMakeNoRequest() = runTest {
        val (p, http) = provider()
        assertTrue(p.nearby(center, 1500, "no-such-category").isEmpty())
        assertTrue(http.forms.isEmpty())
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
