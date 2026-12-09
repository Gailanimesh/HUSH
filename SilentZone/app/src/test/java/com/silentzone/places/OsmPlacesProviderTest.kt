package com.silentzone.places

import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.OsmPlacesProvider
import com.silentzone.data.places.Place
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
        private val latencyMs: Long = 0,
        /** The answer to every call once [responses] has run out. */
        private val otherwise: HttpResponse? = null
    ) : HttpClient {
        val urls = mutableListOf<String>()
        val forms = mutableListOf<Map<String, String>>()
        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            urls += url
            failure?.let { throw it }
            return next()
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
            return next()
        }
        private fun next(): HttpResponse =
            if (responses.isNotEmpty()) responses.removeAt(0) else otherwise ?: error("no response queued")
    }

    private val center = GeoPoint(12.9716, 77.5946)
    private val indiranagar = GeoPoint(12.9719, 77.6412)

    private fun osm(
        photon: FakeHttp,
        overpass: FakeHttp = FakeHttp(mutableListOf()),
        mirrors: List<String> = listOf("https://m1", "https://m2")
    ) = OsmPlacesProvider(overpass, mirrors, photonHttp = photon)

    /** A Photon answering every call with HTTP 503, so Nearby falls back to the shared Overpass query. */
    private fun failingPhoton() = FakeHttp(mutableListOf(), otherwise = HttpResponse(503, ""))

    /** Nearby through the Overpass backup: Photon is down and Overpass answers with [r] in order. */
    private fun viaOverpass(vararg r: HttpResponse): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(r.toMutableList())
        return osm(failingPhoton(), http) to http
    }

    /** Photon answers with [r] in order; Overpass has nothing queued. */
    private fun photon(vararg r: HttpResponse): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(r.toMutableList())
        return osm(http) to http
    }

    /** One element per category: a temple, a cinema and a café. */
    private val mixed = """{"elements":[
        {"type":"node","id":1,"lat":12.9721,"lon":77.5950,"tags":{"amenity":"place_of_worship","religion":"hindu","name":"Sri Ganesha Temple"}},
        {"type":"node","id":2,"lat":12.9731,"lon":77.5960,"tags":{"amenity":"cinema","name":"Rex Cinema"}},
        {"type":"node","id":3,"lat":12.9741,"lon":77.5970,"tags":{"amenity":"cafe","name":"Corner Cafe"}}
    ]}"""

    private val noFeatures = """{"type":"FeatureCollection","features":[]}"""

    private val worship = CategoryRule.CATEGORY_WORSHIP
    private val theater = CategoryRule.CATEGORY_THEATER
    private val cafe = CategoryRule.CATEGORY_CAFE
    private val office = CategoryRule.CATEGORY_OFFICE
    private val healthcare = CategoryRule.CATEGORY_HEALTHCARE

    @Test
    fun nearbyAsksPhotonReverseWithCategoryTags() = runTest {
        val photon = FakeHttp(MutableList(3) { HttpResponse(200, noFeatures) })
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val p = osm(photon, overpass)
        p.nearby(center, 1000, office)
        p.nearby(center, 300, cafe)
        p.nearby(center, 2500, worship)
        assertEquals(
            listOf(
                "https://photon.komoot.io/reverse?lat=12.9716&lon=77.5946&radius=1&limit=50" +
                    "&osm_tag=office&osm_tag=amenity%3Acoworking_space&osm_tag=amenity%3Aconference_centre",
                "https://photon.komoot.io/reverse?lat=12.9716&lon=77.5946&radius=0.3&limit=50&osm_tag=amenity%3Acafe",
                "https://photon.komoot.io/reverse?lat=12.9716&lon=77.5946&radius=2.5&limit=50" +
                    "&osm_tag=amenity%3Aplace_of_worship"
            ),
            photon.urls
        )
        // GETs only, and nothing for Overpass.
        assertTrue(photon.forms.isEmpty())
        assertTrue(overpass.urls.isEmpty())
    }

    @Test
    fun photonNearbyBuildsPlaces() = runTest {
        val fixture = fixture("photon_reverse_healthcare.json")
        val (p, _) = photon(HttpResponse(200, fixture), HttpResponse(200, fixture))
        // In Photon's order; the unnamed clinic and Manipal Hospital (1.6 km away) are dropped.
        assertEquals(
            listOf(
                Place("osm:n/4820117731", "Apollo Clinic", healthcare, "Clinic", "HAL 2nd Stage, Bengaluru", 12.9700, 77.6408),
                Place("osm:n/6203345518", "Dr. Murthy's Clinic", healthcare, "Doctor", "Indiranagar", 12.9688, 77.6445),
                // Live /reverse shape: the city names a neighbourhood before the city itself.
                Place("osm:n/7104482215", "Sri Sai Clinic", healthcare, "Clinic", "Old Thippasandra, Bangalore", 12.9738, 77.6468),
                Place(
                    "osm:w/118745329", "Chinmaya Mission Hospital", healthcare, "Hospital", "Indiranagar, Bengaluru",
                    12.9781, 77.6380
                )
            ),
            p.nearby(indiranagar, 1000, healthcare)
        )
        // Sri Sai Clinic is 640 m away, Chinmaya Mission Hospital 770 m.
        assertEquals(
            listOf("Apollo Clinic", "Dr. Murthy's Clinic"),
            p.nearby(indiranagar, 600, healthcare).map { it.name }
        )
    }

    @Test
    fun photonNearbyDropsWhatItCannotPlaceAndKeepsNamesIntact() = runTest {
        val (p, _) = photon(HttpResponse(200, fixture("photon_reverse_worship.json")))
        // Dropped: a building=temple (not a Hush category), a feature without coordinates, one with a null longitude.
        assertEquals(
            listOf(
                Place("osm:n/7712030114", "ಶ್ರೀ ರಾಮ ಮಂದಿರ", worship, "Place of worship", "HAL 2nd Stage, Bengaluru", 12.9725, 77.6418),
                Place("osm:n/5877201954", "Masjid-e-Noor", worship, "Place of worship", "Indiranagar, Bengaluru", 12.9700, 77.6440)
            ),
            p.nearby(indiranagar, 1000, worship)
        )
    }

    @Test
    fun photonUnavailableFallsBackToSharedOverpassQuery() = runTest {
        val photon = FakeHttp(
            mutableListOf(HttpResponse(503, ""), HttpResponse(200, "<html>Bad gateway"), HttpResponse(429, ""))
        )
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)), latencyMs = 1_000)
        val p = osm(photon, overpass)
        // At once, so that no category finds the Overpass answer already cached.
        val results = listOf(worship, theater, cafe)
            .map { category -> async { p.nearby(center, 1500, category) } }
            .awaitAll()
        assertEquals(
            listOf(listOf("osm:node/1"), listOf("osm:node/2"), listOf("osm:node/3")),
            results.map { list -> list.map { it.id } }
        )
        // Photon was asked once: after failing it is skipped for a minute. One shared Overpass
        // query answered all three.
        assertEquals(1, photon.urls.size)
        assertTrue(photon.urls.all { it.startsWith("https://photon.komoot.io/reverse?") })
        assertEquals(1, overpass.forms.size)
    }

    @Test
    fun aCachedOverpassAnswerIsServedWithoutAskingPhoton() = runTest {
        var clock = 1_000_000L
        val photon = FakeHttp(mutableListOf(HttpResponse(503, ""), HttpResponse(200, noFeatures)))
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val p = OsmPlacesProvider(overpass, listOf("https://m1", "https://m2"), now = { clock }, photonHttp = photon)
        p.nearby(center, 1500, worship)
        assertEquals(listOf("osm:node/2"), p.nearby(center, 1500, theater).map { it.id })
        assertEquals(1, photon.urls.size)
        assertEquals(1, overpass.forms.size)
        // Another radius is another area, with no Overpass answer yet: once Photon's minute off
        // has passed, Photon is asked.
        clock += 60_001
        assertTrue(p.nearby(center, 3000, theater).isEmpty())
        assertEquals(2, photon.urls.size)
        assertEquals(1, overpass.forms.size)
    }

    @Test
    fun photonBodyWithoutFeaturesIsUnavailable() = runTest {
        val noArray = HttpResponse(200, """{"type":"FeatureCollection"}""")
        val (p, _) = photon(noArray, noArray)
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.suggest("st mary", null) })
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.placeAt(center) })
        // Nearby takes it as Photon failing, and asks Overpass.
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val q = osm(FakeHttp(mutableListOf(noArray)), overpass)
        assertEquals(listOf("osm:node/1"), q.nearby(center, 1500, worship).map { it.id })
        assertEquals(1, overpass.forms.size)
    }

    @Test
    fun photonOfflineIsNotRetriedOnOverpass() = runTest {
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val p = osm(FakeHttp(mutableListOf(), PlacesException(PlacesException.Kind.OFFLINE, "offline")), overpass)
        assertEquals(PlacesException.Kind.OFFLINE, kindOf { p.nearby(center, 1500, worship) })
        assertTrue(overpass.urls.isEmpty())
    }

    @Test
    fun photonEmptyResultDoesNotAskOverpass() = runTest {
        val photon = FakeHttp(mutableListOf(HttpResponse(200, noFeatures)))
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val p = osm(photon, overpass)
        assertTrue(p.nearby(center, 1500, worship).isEmpty())
        assertEquals(1, photon.urls.size)
        assertTrue(overpass.urls.isEmpty())
    }

    @Test
    fun nearbyBuildsOneQueryWithCategoryTagsAndRadius() = runTest {
        val (p, http) = viaOverpass(HttpResponse(200, fixture("overpass_worship.json")))
        p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        val q = http.forms.single().getValue("data")
        assertTrue(q.contains("[timeout:55]"))
        assertTrue(q.contains("[\"amenity\"=\"place_of_worship\"](around:1500,12.9716,77.5946)"))
        assertTrue(q.contains("out center tags;"))
        assertFalse(Regex("""out\s+\d""").containsMatchIn(q))
    }

    @Test
    fun allCategoriesShareOneOverpassQuery() = runTest {
        val (p, http) = viaOverpass(HttpResponse(200, mixed))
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
        val p = osm(failingPhoton(), http)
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
        OsmPlacesProvider(http, photonHttp = failingPhoton()).nearby(center, 1500, worship)
        assertEquals(
            listOf(
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
                "https://overpass-api.de/api/interpreter"
            ),
            http.urls
        )
        http.forms.forEach { assertTrue(it.getValue("data").contains("[timeout:55]")) }
    }

    @Test
    fun aFailedPhotonIsSkippedForAMinute() = runTest {
        var clock = 1_000_000L
        val photon = FakeHttp(
            mutableListOf(HttpResponse(503, ""), HttpResponse(200, fixture("photon_search.json")))
        )
        val p = OsmPlacesProvider(FakeHttp(mutableListOf()), listOf("https://m1"), now = { clock }, photonHttp = photon)
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.suggest("st mary", center) })
        clock += 59_000
        // Within the minute: failed at once, without waiting on Photon again.
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.suggest("st mary", center) })
        assertEquals(1, photon.urls.size)
        clock += 1_001
        assertTrue(p.suggest("st mary", center).isNotEmpty())
        assertEquals(2, photon.urls.size)
    }

    @Test
    fun theNextQueryStartsAtTheMirrorThatAnswered() = runTest {
        val http = FakeHttp(
            mutableListOf(HttpResponse(504, ""), HttpResponse(200, mixed), HttpResponse(200, mixed))
        )
        val p = OsmPlacesProvider(http, listOf("https://m1", "https://m2"), photonHttp = failingPhoton())
        p.nearby(center, 1500, worship)
        p.nearby(center, 3000, worship)
        assertEquals(listOf("https://m1", "https://m2", "https://m2"), http.urls)
    }

    @Test
    fun sharedResultsExpireAfterTwoMinutes() = runTest {
        var clock = 1_000_000L
        val http = FakeHttp(mutableListOf(HttpResponse(200, mixed), HttpResponse(200, mixed)))
        val p = OsmPlacesProvider(http, listOf("https://m1", "https://m2"), now = { clock }, photonHttp = failingPhoton())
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
        val (p, http) = viaOverpass(HttpResponse(200, mixed), HttpResponse(200, mixed))
        p.nearby(GeoPoint(12.97161, 77.59459), 1500, worship)
        p.nearby(GeoPoint(12.97164, 77.59461), 1500, theater)
        assertEquals(1, http.forms.size)
        assertTrue(http.forms[0].getValue("data").contains("(around:1500,12.9716,77.5946)"))
        p.nearby(GeoPoint(12.97164, 77.59461), 3000, theater)
        assertEquals(2, http.forms.size)
    }

    @Test
    fun failedQueriesAreNotCached() = runTest {
        val (p, http) = viaOverpass(HttpResponse(504, ""), HttpResponse(504, ""), HttpResponse(200, mixed))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.nearby(center, 1500, worship) })
        assertEquals(listOf("osm:node/1"), p.nearby(center, 1500, worship).map { it.id })
        assertEquals(3, http.forms.size)
    }

    @Test
    fun aCancelledCallerDoesNotFailTheCallersWaitingWithIt() = runTest {
        val http = FakeHttp(mutableListOf(HttpResponse(200, mixed)), latencyMs = 1_000)
        val p = osm(failingPhoton(), http)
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
        val p = osm(failingPhoton(), http, listOf("https://m1"))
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
            mutableListOf(
                // Nearby: Photon fails, so Overpass is asked.
                HttpResponse(503, ""),
                HttpResponse(200, fixture("photon_search.json")),
                HttpResponse(200, fixture("photon_reverse.json"))
            )
        )
        var clock = 1_000_000L
        val p = OsmPlacesProvider(overpass, listOf("https://m1"), now = { clock }, photonHttp = photon)
        p.nearby(center, 1500, worship)
        clock += 60_001 // past Photon's minute off after failing
        p.suggest("st mary", center)
        p.placeAt(center)
        assertEquals(listOf("https://m1"), overpass.urls)
        assertEquals(3, photon.urls.size)
        assertTrue(photon.urls.all { it.startsWith("https://photon.komoot.io/") })
    }

    @Test
    fun cacheClockCountsDeepSleep() = runTest {
        // The default clock must keep running while the phone sleeps, or a result from hours ago
        // would still count as two minutes old.
        val (p, http) = viaOverpass(HttpResponse(200, mixed), HttpResponse(200, mixed))
        p.nearby(center, 1500, worship)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(3))
        p.nearby(center, 1500, theater)
        assertEquals(2, http.forms.size)
    }

    @Test
    fun unknownCategoryMakesNoRequest() = runTest {
        val photon = FakeHttp(mutableListOf())
        val overpass = FakeHttp(mutableListOf())
        assertTrue(osm(photon, overpass).nearby(center, 1500, "no-such-category").isEmpty())
        assertTrue(photon.urls.isEmpty())
        assertTrue(overpass.urls.isEmpty())
    }

    @Test
    fun unnamedElementsDroppedAndUnicodeKept() = runTest {
        val (p, _) = viaOverpass(HttpResponse(200, fixture("overpass_worship.json")))
        val res = p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        assertTrue(res.all { it.name.isNotBlank() })
        assertTrue(res.any { it.name == "ಶ್ರೀ ಗಣೇಶ ದೇವಸ್ಥಾನ" })
        assertEquals(3, res.size)
    }

    @Test
    fun resultsCarryCategoryAndTypeLabelFromTags() = runTest {
        val (p, _) = viaOverpass(HttpResponse(200, fixture("overpass_worship.json")))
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
        val (p, http) = viaOverpass(
            HttpResponse(200, fixture("overpass_remark.json")),
            HttpResponse(200, fixture("overpass_worship.json"))
        )
        val res = p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
        assertEquals(listOf("https://m1", "https://m2"), http.urls)
        assertEquals(3, res.size)
    }

    @Test
    fun allMirrorsFailingThrowsUnavailable() = runTest {
        val (p, _) = viaOverpass(HttpResponse(504, ""), HttpResponse(504, ""))
        try {
            p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.UNAVAILABLE, e.kind)
        }
    }

    @Test
    fun suggestBiasesToNearAndParsesPhoton() = runTest {
        val (p, http) = photon(HttpResponse(200, fixture("photon_search.json")))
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
        val (p, http) = photon()
        assertTrue(p.suggest(" a ", null).isEmpty())
        assertTrue(http.urls.isEmpty())
    }

    /** Overpass fails with [t] on every call; Photon is down, so Nearby reaches Overpass. */
    private fun failing(t: Throwable): Pair<OsmPlacesProvider, FakeHttp> {
        val http = FakeHttp(mutableListOf(), t)
        return osm(failingPhoton(), http) to http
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

    private suspend fun cancellationOf(block: suspend () -> Unit): kotlinx.coroutines.CancellationException {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            return e
        }
        fail("expected cancellation")
        throw IllegalStateException()
    }

    @Test
    fun all429MirrorsThrowQuota() = runTest {
        val (p, _) = viaOverpass(HttpResponse(429, ""), HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun mixed429And504ThrowQuota() = runTest {
        val (p, _) = viaOverpass(HttpResponse(504, ""), HttpResponse(429, ""))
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
        val (p, _) = viaOverpass(HttpResponse(200, "<html>nope"), HttpResponse(200, "{bad"))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun photonNon2xxMapsToUnavailableAnd429ToQuota() = runTest {
        val (p500, _) = photon(HttpResponse(503, ""))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p500.suggest("st mary", null) })
        val (p429, _) = photon(HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { p429.suggest("st mary", null) })
        val (r429, _) = photon(HttpResponse(429, ""))
        assertEquals(PlacesException.Kind.QUOTA, kindOf { r429.placeAt(center) })
    }

    @Test
    fun malformedPhotonBodyThrowsUnavailable() = runTest {
        val (p, _) = photon(HttpResponse(200, "not json"))
        assertEquals(PlacesException.Kind.UNAVAILABLE, kindOf { p.suggest("st mary", null) })
    }

    @Test
    fun cancellationEscapesUnchanged() = runTest {
        val ce = kotlinx.coroutines.CancellationException("cancelled")
        // From Photon, for Nearby and suggestions alike; Nearby does not go on to Overpass.
        val overpass = FakeHttp(mutableListOf(HttpResponse(200, mixed)))
        val p = osm(FakeHttp(mutableListOf(), ce), overpass)
        assertSame(ce, cancellationOf { p.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
        assertSame(ce, cancellationOf { p.suggest("st mary", null) })
        assertTrue(overpass.urls.isEmpty())
        // From Overpass, after Photon failed.
        val (q, _) = failing(ce)
        assertSame(ce, cancellationOf { q.nearby(center, 1500, CategoryRule.CATEGORY_WORSHIP) })
    }

    @Test
    fun resolveUsesHumanisedOsmValueFromLatestSuggest() = runTest {
        val (p, _) = photon(HttpResponse(200, fixture("photon_search.json")))
        val first = p.suggest("st mary", center).first()
        val place = p.resolve(first)
        assertEquals("Place of worship", place?.typeLabel)
        assertEquals(first.primary, place?.name)
    }

    @Test
    fun placeAtUsesPhotonReverse() = runTest {
        val (p, http) = photon(HttpResponse(200, fixture("photon_reverse.json")))
        val place = p.placeAt(GeoPoint(12.9837, 77.6046))
        assertTrue(http.urls.single().contains("/reverse?lat=12.9837&lon=77.6046"))
        assertEquals("Blue Tokai", place?.name)
    }

    /** A /reverse answer holding one café with these address properties. */
    private fun reverseAnswer(vararg address: Pair<String, String>): HttpResponse {
        val props = address.joinToString("") { (k, v) -> ",\"$k\":\"$v\"" }
        return HttpResponse(
            200,
            """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[77.6412,12.9719]},"properties":{"osm_type":"N","osm_id":1,"osm_key":"amenity","osm_value":"cafe","name":"Third Wave Coffee"$props}}]}"""
        )
    }

    @Test
    fun placeAtAreaIsTheNeighbourhoodAndTheCity() = runTest {
        val cases = listOf(
            // Live /reverse shape: a locality, and a city that names a neighbourhood first.
            reverseAnswer(
                "street" to "9th Main Road", "locality" to "Old Thippasandra", "city" to "Indira Nagar, Bangalore",
                "county" to "Bangalore East", "state" to "Karnataka"
            ) to "Old Thippasandra, Bangalore",
            reverseAnswer("locality" to "Indiranagar", "city" to "Bengaluru", "state" to "Karnataka") to "Indiranagar, Bengaluru",
            reverseAnswer("locality" to "Shivaji Nagar", "city" to "Shivajinagar, Bengaluru") to "Shivaji Nagar, Bengaluru",
            reverseAnswer("locality" to " ", "district" to "Richmond Town", "city" to "Bengaluru") to "Richmond Town, Bengaluru",
            reverseAnswer("locality" to "Indiranagar", "state" to "Karnataka") to "Indiranagar",
            reverseAnswer("city" to "Indira Nagar, Bangalore", "state" to "Karnataka") to "Indira Nagar, Bangalore",
            reverseAnswer("county" to "Bangalore East", "state" to "Karnataka") to "Karnataka",
            reverseAnswer("country" to "India") to null
        )
        val (p, _) = photon(*cases.map { it.first }.toTypedArray())
        cases.forEachIndexed { i, (_, area) -> assertEquals("case $i", area, p.placeAt(indiranagar)?.area) }
    }

    @Test
    fun placeAtSkipsFeaturesWithoutUsableCoordinates() = runTest {
        val (p, _) = photon(
            HttpResponse(
                200,
                """{"type":"FeatureCollection","features":[
                    {"type":"Feature","geometry":{"type":"Point","coordinates":[null,12.9720]},"properties":{"osm_type":"N","osm_id":1,"osm_key":"amenity","osm_value":"cafe","name":"Broken Cafe"}},
                    {"type":"Feature","geometry":{"type":"Point","coordinates":[77.6413,12.9721]},"properties":{"osm_type":"N","osm_id":2,"osm_key":"amenity","osm_value":"cafe","name":"Third Wave Coffee"}}
                ]}"""
            )
        )
        assertEquals("Third Wave Coffee", p.placeAt(indiranagar)?.name)
    }
}
