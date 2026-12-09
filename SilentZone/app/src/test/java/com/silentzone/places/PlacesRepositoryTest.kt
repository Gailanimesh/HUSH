package com.silentzone.places

import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.OsmPlacesProvider
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.PlacesProvider
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.Suggestion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class PlacesRepositoryTest {

    private val center = GeoPoint(12.0, 77.0)

    private fun place(id: String, name: String, lat: Double, lng: Double = 77.0) =
        Place(id = id, name = name, category = "cafe", typeLabel = "Cafe", area = null, latitude = lat, longitude = lng)

    private class FakeProvider(
        override val id: String,
        val onNearby: suspend (String) -> List<Place> = { emptyList() },
        val onSuggest: suspend (String) -> List<Suggestion> = { emptyList() }
    ) : PlacesProvider {
        var calls = 0
        val suggestNear = mutableListOf<GeoPoint?>()
        override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
            calls++
            return onNearby(category)
        }
        override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
            calls++
            suggestNear += near
            return onSuggest(query)
        }
        override suspend fun resolve(suggestion: Suggestion): Place? = null
        override suspend fun placeAt(point: GeoPoint): Place? = null
    }

    private fun TestScope.newRepo(
        primary: PlacesProvider,
        fallback: PlacesProvider?,
        isHidden: (Place) -> Boolean = { false }
    ) = PlacesRepository(primary, fallback, isHidden, StandardTestDispatcher(testScheduler))

    private fun suggestion(id: String) = Suggestion(id, id, null, null, null)

    @Test
    fun nearbyEmitsAfterEachCategoryAndEndsSortedCappedDeduped() = runTest {
        val a = (0 until 40).map { place("a-$it", "A $it", 12.0 + (it + 1) * 0.0003) } +
            place("a-cafe", "Cafe X", 12.0005)
        // a-0 again, ~22 m out (the first copy is ~33 m out): both inside the cap, and under a name
        // unlike "A 0", so only the id dedupe can merge them.
        val b = (0 until 40).map { place("b-$it", "B $it", 12.0 + (it + 1) * 0.0003 + 0.0001) } +
            place("a-0", "Zed Lounge", 12.0002) +
            place("b-cafe", "Cafe X", 12.0005 + 0.00027)
        val provider = FakeProvider("osm", onNearby = { if (it == "a") a else b })
        val repo = newRepo(provider, null)

        val emissions = repo.nearby(center, 1000, setOf("a", "b")).toList()

        assertEquals(2, emissions.size)
        val last = emissions.last()
        assertEquals(60, last.size)
        assertEquals(last.size, last.map { it.id }.toSet().size)
        assertEquals("Zed Lounge", last.single { it.id == "a-0" }.name) // one row for a-0: the nearer copy
        assertEquals(last.sortedBy { it.distanceMeters }, last)
        assertTrue(last.count { it.name == "Cafe X" } <= 1)
        // Cafe X sits ~55 m from the centre, so it must survive the cap.
        assertEquals(1, last.count { it.name == "Cafe X" })
    }

    @Test
    fun distanceIsComputedFromCenter() = runTest {
        val provider = FakeProvider("osm", onNearby = { listOf(place("n", "North", 12.0 + 1000.0 / 111_320.0)) })
        val result = newRepo(provider, null).nearby(center, 2000, setOf("x")).toList().last()
        assertTrue(result.single().distanceMeters in 990..1010)
    }

    @Test
    fun olaUnavailableFallsBackToOsm() = runTest {
        val primary = FakeProvider(
            "ola",
            onNearby = { throw PlacesException(PlacesException.Kind.UNAVAILABLE) },
            onSuggest = { throw PlacesException(PlacesException.Kind.UNAVAILABLE) }
        )
        val fallback = FakeProvider(
            "osm",
            onNearby = { listOf(place("o1", "Osm", 12.001)) },
            onSuggest = { listOf(suggestion("s1")) }
        )
        val repo = newRepo(primary, fallback)
        assertEquals("o1", repo.nearby(center, 1000, setOf("x")).toList().last().single().id)
        assertEquals("s1", repo.suggest("q", null).single().id)
    }

    @Test
    fun olaQuotaFallsBackToOsm() = runTest {
        val primary = FakeProvider(
            "ola",
            onNearby = { throw PlacesException(PlacesException.Kind.QUOTA) },
            onSuggest = { throw PlacesException(PlacesException.Kind.QUOTA) }
        )
        val fallback = FakeProvider(
            "osm",
            onNearby = { listOf(place("o1", "Osm", 12.001)) },
            onSuggest = { listOf(suggestion("s1")) }
        )
        val repo = newRepo(primary, fallback)
        assertEquals("o1", repo.nearby(center, 1000, setOf("x")).toList().last().single().id)
        assertEquals("s1", repo.suggest("q", null).single().id)
    }

    @Test
    fun offlineIsNotRetried() = runTest {
        val primary = FakeProvider(
            "ola",
            onNearby = { throw PlacesException(PlacesException.Kind.OFFLINE) },
            onSuggest = { throw PlacesException(PlacesException.Kind.OFFLINE) }
        )
        val fallback = FakeProvider(
            "osm",
            onNearby = { listOf(place("o1", "Osm", 12.001)) },
            onSuggest = { throw PlacesException(PlacesException.Kind.OFFLINE) }
        )
        val repo = newRepo(primary, fallback)
        try {
            repo.nearby(center, 1000, setOf("x")).toList()
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.OFFLINE, e.kind)
        }
        assertEquals(0, fallback.calls)
        // Suggestions ask both providers at once under Ola (no retry): offline on both stays offline.
        try {
            repo.suggest("q", null)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.OFFLINE, e.kind)
        }
    }

    // Degrees of latitude per kilometre, near enough for ordering.
    private fun kmNorth(km: Double) = 12.0 + km / 111.0

    private fun located(id: String, name: String, km: Double, lng: Double = 77.0) =
        Suggestion(id, name, null, kmNorth(km), lng)

    @Test
    fun suggestMergesOlaAndPhotonWhenOlaIsPrimary() = runTest {
        val a = located("ola:A", "Maison DU Brownie & Cheese Cake Pvt Ltd", 2.9)
        val b = located("ola:B", "Hudson Memorial Church", 9.8)
        val c = located("osm:C", "St. Mary's Basilica", 1.8)
        // Photon's copy of A, ~5 m from Ola's.
        val aCopy = Suggestion("osm:A", "Maison DU Brownie And Cheese Cake", null, kmNorth(2.9) + 0.00005, 77.0)
        val ok = newRepo(
            FakeProvider("ola", onSuggest = { listOf(a, b) }),
            FakeProvider("osm", onSuggest = { listOf(c, aCopy) })
        )
        assertEquals(listOf("osm:C", "ola:A", "ola:B"), ok.suggest("q", center).map { it.id })

        val olaDown = newRepo(
            FakeProvider("ola", onSuggest = { throw PlacesException(PlacesException.Kind.QUOTA) }),
            FakeProvider("osm", onSuggest = { listOf(c, aCopy) })
        )
        assertEquals(listOf("osm:C", "osm:A"), olaDown.suggest("q", center).map { it.id })

        val photonDown = newRepo(
            FakeProvider("ola", onSuggest = { listOf(b, a) }),
            FakeProvider("osm", onSuggest = { throw PlacesException(PlacesException.Kind.UNAVAILABLE) })
        )
        assertEquals(listOf("ola:A", "ola:B"), photonDown.suggest("q", center).map { it.id })

        val olaError = PlacesException(PlacesException.Kind.QUOTA, "ola")
        val bothDown = newRepo(
            FakeProvider("ola", onSuggest = { throw olaError }),
            FakeProvider("osm", onSuggest = { throw PlacesException(PlacesException.Kind.UNAVAILABLE, "osm") })
        )
        try {
            bothDown.suggest("q", center)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertSame(olaError, e)
        }
    }

    @Test
    fun mergedSuggestionsPutUnlocatedLastAndCapAtEight() = runTest {
        val ola = listOf(
            Suggestion("ola:noloc", "Somewhere Without A Pin", null, null, null),
            located("ola:far", "Far Temple", 5.0),
            located("ola:twin", "Corner Bakery", 3.0)
        )
        val photon = listOf(
            Suggestion("osm:noloc", "Another Unpinned Place", null, null, null),
            // Same name as Ola's twin but no coordinates: names alone decide, exactly.
            Suggestion("osm:twin", "Corner Bakery", null, null, null),
            // Similar but not the same name, and no coordinates: kept.
            Suggestion("osm:bakery", "Corner Bakery Express", null, null, null)
        ) + (1..6).map { located("osm:n$it", "Place $it", it * 0.1) }
        val repo = newRepo(FakeProvider("ola", onSuggest = { ola }), FakeProvider("osm", onSuggest = { photon }))
        assertEquals(
            listOf("osm:n1", "osm:n2", "osm:n3", "osm:n4", "osm:n5", "osm:n6", "ola:twin", "ola:far"),
            repo.suggest("q", center).map { it.id }
        )
        val fewer = newRepo(
            FakeProvider("ola", onSuggest = { ola }),
            FakeProvider("osm", onSuggest = { photon.take(3) })
        )
        assertEquals(
            listOf("ola:twin", "ola:far", "ola:noloc", "osm:noloc", "osm:bakery"),
            fewer.suggest("q", center).map { it.id }
        )
    }

    @Test
    fun aLocatedCopyReplacesAnUnlocatedOne() = runTest {
        // Ola's copy has no coordinates; Photon's is placed. Only the placed one is usable.
        val repo = newRepo(
            FakeProvider("ola", onSuggest = {
                listOf(Suggestion("ola:basilica", "St. Mary's Basilica", null, null, null), located("ola:far", "Far Temple", 5.0))
            }),
            FakeProvider("osm", onSuggest = {
                listOf(located("osm:near", "Near Cafe", 1.0), located("osm:basilica", "St. Mary's Basilica", 1.8))
            })
        )
        assertEquals(listOf("osm:near", "osm:basilica", "ola:far"), repo.suggest("q", center).map { it.id })
    }

    @Test
    fun mergedSuggestionsAskBothProvidersAtOnce() = runTest {
        val repo = newRepo(
            FakeProvider("ola", onSuggest = { delay(1_000); listOf(located("ola:1", "One", 1.0)) }),
            FakeProvider("osm", onSuggest = { delay(1_000); listOf(located("osm:2", "Two", 2.0)) })
        )
        assertEquals(listOf("ola:1", "osm:2"), repo.suggest("q", center).map { it.id })
        assertEquals(1_000, currentTime)
    }

    @Test
    fun photonBodyWithoutFeaturesKeepsOlaSuggestionsAndFailsOsmAlone() = runTest {
        // A 200 from Photon without a features array is malformed, not "no results".
        val photon = object : HttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): HttpResponse =
                HttpResponse(200, """{"type":"FeatureCollection"}""")
            override suspend fun postForm(
                url: String,
                form: Map<String, String>,
                headers: Map<String, String>
            ): HttpResponse = error("Photon is GET only")
        }
        val osm = OsmPlacesProvider(photon, photonHttp = photon)
        val ola = located("ola:A", "Hudson Memorial Church", 1.0)
        val underOla = newRepo(FakeProvider("ola", onSuggest = { listOf(ola) }), osm)
        assertEquals(listOf(ola), underOla.suggest("hudson", center))
        try {
            newRepo(osm, null).suggest("hudson", center)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.UNAVAILABLE, e.kind)
        }
    }

    @Test
    fun suggestWithoutOlaKeepsProviderOrder() = runTest {
        val list = (1..10).map { located("osm:$it", "Place $it", 10.0 - it) }
        val repo = newRepo(FakeProvider("osm", onSuggest = { list }), null)
        assertEquals(list, repo.suggest("q", center))
    }

    /** Each emission's ids, with the virtual time it arrived counted from the start of collection. */
    private suspend fun TestScope.timedIds(flow: Flow<List<Suggestion>>): List<Pair<Long, List<String>>> {
        val start = currentTime
        val out = mutableListOf<Pair<Long, List<String>>>()
        flow.collect { list -> out += (currentTime - start) to list.map { it.id } }
        return out
    }

    @Test
    fun suggestionsShowOlaFirstThenMergeInPhoton() = runTest {
        val repo = newRepo(
            FakeProvider("ola", onSuggest = { delay(300); listOf(located("ola:A", "Corner Bakery", 2.0)) }),
            FakeProvider("osm", onSuggest = { delay(3_000); listOf(located("osm:B", "St. Mary's Basilica", 1.0)) })
        )
        assertEquals(
            listOf(300L to listOf("ola:A"), 3_000L to listOf("osm:B", "ola:A")),
            timedIds(repo.suggestions("q", center))
        )
    }

    @Test
    fun suggestionsKeepOlasCopyWhenPhotonAnswersFirst() = runTest {
        // Photon's list is shown on its own first; the merged list then keeps Ola's copy of a
        // venue both found, exactly as suggest() does.
        val olaCopy = located("ola:A", "Maison DU Brownie & Cheese Cake Pvt Ltd", 2.9)
        val photonCopy = Suggestion("osm:A", "Maison DU Brownie And Cheese Cake", null, kmNorth(2.9) + 0.00005, 77.0)
        val repo = newRepo(
            FakeProvider("ola", onSuggest = { delay(700); listOf(olaCopy, located("ola:B", "Hudson Memorial Church", 9.8)) }),
            FakeProvider("osm", onSuggest = { delay(100); listOf(photonCopy, located("osm:C", "St. Mary's Basilica", 1.8)) })
        )
        assertEquals(
            listOf(100L to listOf("osm:C", "osm:A"), 700L to listOf("osm:C", "ola:A", "ola:B")),
            timedIds(repo.suggestions("q", center))
        )
    }

    @Test
    fun suggestionsEmitOnceWhenOneSideFails() = runTest {
        val a = located("ola:A", "Corner Bakery", 2.0)
        val b = located("ola:B", "Hudson Memorial Church", 9.8)
        val c = located("osm:C", "St. Mary's Basilica", 1.8)

        // Photon fails after Ola has answered: Ola's list stands and nothing more is emitted.
        val photonFailsLate = newRepo(
            FakeProvider("ola", onSuggest = { delay(300); listOf(b, a) }),
            FakeProvider("osm", onSuggest = { delay(3_000); throw PlacesException(PlacesException.Kind.UNAVAILABLE) })
        )
        assertEquals(listOf(300L to listOf("ola:A", "ola:B")), timedIds(photonFailsLate.suggestions("q", center)))

        // Photon fails before Ola answers: Ola's list, once, when it arrives.
        val photonFailsEarly = newRepo(
            FakeProvider("ola", onSuggest = { delay(300); listOf(b, a) }),
            FakeProvider("osm", onSuggest = { delay(100); throw PlacesException(PlacesException.Kind.UNAVAILABLE) })
        )
        assertEquals(listOf(300L to listOf("ola:A", "ola:B")), timedIds(photonFailsEarly.suggestions("q", center)))

        // Ola is out of quota: Photon's list, once, when Photon answers.
        val olaDown = newRepo(
            FakeProvider("ola", onSuggest = { throw PlacesException(PlacesException.Kind.QUOTA) }),
            FakeProvider("osm", onSuggest = { delay(3_000); listOf(a.copy(id = "osm:A"), c) })
        )
        assertEquals(listOf(3_000L to listOf("osm:C", "osm:A")), timedIds(olaDown.suggestions("q", center)))
    }

    @Test
    fun suggestionsThrowThePrimaryFailureWhenBothFail() = runTest {
        val olaError = PlacesException(PlacesException.Kind.QUOTA, "ola")
        // Whichever side fails first, the failure reported is Ola's.
        for ((olaMs, photonMs) in listOf(300L to 3_000L, 3_000L to 300L)) {
            val repo = newRepo(
                FakeProvider("ola", onSuggest = { delay(olaMs); throw olaError }),
                FakeProvider("osm", onSuggest = { delay(photonMs); throw PlacesException(PlacesException.Kind.UNAVAILABLE, "osm") })
            )
            val seen = mutableListOf<List<Suggestion>>()
            try {
                repo.suggestions("q", center).collect { seen += it }
                fail("expected exception")
            } catch (e: PlacesException) {
                assertSame(olaError, e)
            }
            assertEquals(emptyList<List<Suggestion>>(), seen)
        }
    }

    @Test
    fun withoutARankingPointSuggestionsKeepProviderOrder() = runTest {
        // A picker that knows no location ranks nothing: Ola's list as Ola gave it, then Photon's,
        // deduped and capped as usual, although Photon's lie nearer the point the providers were asked about.
        val ola = listOf(
            located("ola:far", "Far Temple", 9.0),
            Suggestion("ola:basilica", "St. Mary's Basilica", null, null, null),
            located("ola:bakery", "Corner Bakery", 3.0),
            located("ola:near", "Near Cafe", 0.6)
        )
        val photon = listOf(
            located("osm:p1", "Place 1", 0.1),
            // Photon's copy of Ola's bakery, ~5 m away: Ola's copy is kept.
            Suggestion("osm:bakery", "Corner Bakery", null, kmNorth(3.0) + 0.00005, 77.0),
            // Placed where Ola's copy is not: it takes that copy's slot.
            located("osm:basilica", "St. Mary's Basilica", 1.8)
        ) + (2..5).map { located("osm:p$it", "Place $it", it * 0.1) }
        val olaSide = FakeProvider("ola", onSuggest = { delay(300); ola })
        val photonSide = FakeProvider("osm", onSuggest = { delay(3_000); photon })
        val repo = newRepo(olaSide, photonSide)
        val merged = listOf("ola:far", "osm:basilica", "ola:bakery", "ola:near", "osm:p1", "osm:p2", "osm:p3", "osm:p4")

        assertEquals(
            listOf(300L to listOf("ola:far", "ola:basilica", "ola:bakery", "ola:near"), 3_000L to merged),
            timedIds(repo.suggestions("q", center, rankFrom = null))
        )
        assertEquals(merged, repo.suggest("q", center, rankFrom = null).map { it.id })
        // Ranking aside, both providers are still asked near the given point.
        assertEquals(listOf(center, center), olaSide.suggestNear)
        assertEquals(listOf(center, center), photonSide.suggestNear)
    }

    @Test
    fun suggestionsWithoutOlaEmitOnce() = runTest {
        // One provider's list as it came, neither re-sorted nor capped, as suggest() returns it.
        val list = (1..10).map { located("osm:$it", "Place $it", 10.0 - it) }
        val ids = list.map { it.id }
        val osmOnly = newRepo(FakeProvider("osm", onSuggest = { delay(3_000); list }), null)
        assertEquals(listOf(3_000L to ids), timedIds(osmOnly.suggestions("q", center)))

        val olaWithoutBackup = newRepo(FakeProvider("ola", onSuggest = { delay(300); list }), null)
        assertEquals(listOf(300L to ids), timedIds(olaWithoutBackup.suggestions("q", center)))
    }

    @Test
    fun cancellingSuggestionsCancelsBothCalls() = runTest {
        var olaCancelled = false
        var photonCancelled = false
        val waiting = newRepo(
            FakeProvider("ola", onSuggest = { try { awaitCancellation() } finally { olaCancelled = true } }),
            FakeProvider("osm", onSuggest = { try { awaitCancellation() } finally { photonCancelled = true } })
        )
        val job = launch { waiting.suggestions("q", center).collect {} }
        runCurrent()
        job.cancel()
        advanceUntilIdle()
        assertTrue(olaCancelled)
        assertTrue(photonCancelled)
        assertTrue(job.isCancelled)

        // Ola's list is already shown; the collector moving on still cancels Photon's call.
        photonCancelled = false
        val seen = mutableListOf<List<String>>()
        val olaAnswered = newRepo(
            FakeProvider("ola", onSuggest = { listOf(located("ola:A", "Corner Bakery", 2.0)) }),
            FakeProvider("osm", onSuggest = { try { awaitCancellation() } finally { photonCancelled = true } })
        )
        val second = launch { olaAnswered.suggestions("q", center).collect { list -> seen += list.map { it.id } } }
        runCurrent()
        assertEquals(listOf(listOf("ola:A")), seen)
        second.cancel()
        advanceUntilIdle()
        assertTrue(photonCancelled)
        assertTrue(second.isCancelled)
    }

    @Test
    fun nearbyDedupesSameVenueVariants() = runTest {
        // Two names for one café, filed under two categories, ~10 m apart.
        val provider = FakeProvider("ola", onNearby = { category ->
            if (category == "cafe") {
                listOf(place("ola:far", "Maison DU Brownie & Cheese Cake Pvt Ltd", 12.0010 + 0.00009))
            } else {
                listOf(place("ola:near", "Maison DU Brownie And Cheese Cake", 12.0010).copy(category = "office"))
            }
        })
        val last = newRepo(provider, null).nearby(center, 1000, linkedSetOf("cafe", "office")).toList().last()
        assertEquals(listOf("ola:near"), last.map { it.id })
    }

    @Test
    fun partialFailureEmitsWhatSucceeded() = runTest {
        val provider = FakeProvider("osm", onNearby = {
            if (it == "bad") throw PlacesException(PlacesException.Kind.UNAVAILABLE)
            listOf(place("g1", "Good", 12.001))
        })
        val emissions = newRepo(provider, null).nearby(center, 1000, setOf("bad", "good")).toList()
        assertEquals(listOf("g1"), emissions.last().map { it.id })
    }

    @Test
    fun cancellationPropagates() = runTest {
        val started = CompletableDeferred<Unit>()
        var cancelled = false
        val provider = FakeProvider("osm", onNearby = {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        })
        val job = launch { newRepo(provider, null).nearby(center, 1000, setOf("x")).toList() }
        runCurrent()
        assertTrue(started.isCompleted)
        job.cancel()
        advanceUntilIdle()
        assertTrue(cancelled)
        assertTrue(job.isCancelled)
    }

    @Test
    fun hiddenPlacesAreFiltered() = runTest {
        val provider = FakeProvider("osm", onNearby = {
            listOf(place("h", "Hidden", 12.001), place("v", "Visible", 12.002))
        })
        val repo = newRepo(provider, null, isHidden = { it.id == "h" })
        assertEquals(listOf("v"), repo.nearby(center, 1000, setOf("x")).toList().last().map { it.id })
    }

    private suspend fun TestScope.maxInFlight(providerId: String): Int {
        var current = 0
        var max = 0
        val provider = FakeProvider(providerId, onNearby = {
            current++
            max = maxOf(max, current)
            try {
                delay(100)
            } finally {
                current--
            }
            listOf(place("p-$it", "P $it", 12.001))
        })
        newRepo(provider, null).nearby(center, 1000, (1..7).map { "c$it" }.toSet()).toList()
        return max
    }

    @Test
    fun fallbackConcurrencyIsBoundedToTwoUnderOlaPrimary() = runTest {
        var current = 0
        var max = 0
        val primary = FakeProvider("ola", onNearby = { throw PlacesException(PlacesException.Kind.UNAVAILABLE) })
        val fallback = FakeProvider("osm", onNearby = {
            current++
            max = maxOf(max, current)
            try {
                delay(100)
            } finally {
                current--
            }
            listOf(place("p-$it", "P $it", 12.001))
        })
        newRepo(primary, fallback).nearby(center, 1000, (1..7).map { "c$it" }.toSet()).toList()
        assertEquals(2, max)
    }

    @Test
    fun aCampusMappedAsPointAndOutlineIsOnePlace() = runTest {
        // The same hospital as a point and as its building, ~110 m apart; a namesake ~330 m away stays.
        val provider = FakeProvider("osm", onNearby = {
            listOf(
                place("node", "Hinduja Hospital", 12.0010),
                place("way", "Hinduja Hospital", 12.0010 + 0.001),
                place("other", "Hinduja Hospital", 12.0010 + 0.003)
            )
        })
        val last = newRepo(provider, null).nearby(center, 2000, setOf("health")).toList().last()
        assertEquals(listOf("node", "other"), last.map { it.id })
    }

    @Test
    fun nearerDuplicateWins() = runTest {
        // "far" arrives first, "near" later; same name, ~30 m apart.
        val provider = FakeProvider("osm", onNearby = {
            if (it == "far") {
                listOf(place("far-id", "Same Cafe", 12.0010 + 0.00027))
            } else {
                delay(100)
                listOf(place("near-id", "Same Cafe", 12.0010))
            }
        })
        val last = newRepo(provider, null).nearby(center, 1000, linkedSetOf("far", "near")).toList().last()
        assertEquals(listOf("near-id"), last.map { it.id })
    }

    @Test
    fun finalEmissionContainsFullMergedSet() = runTest {
        val provider = FakeProvider("osm", onNearby = { cat ->
            (0 until 10).map {
                place("$cat-$it", "$cat $it", 12.0 + (it + 1) * 0.0005 + if (cat == "b") 0.0002 else 0.0)
            }
        })
        val emissions = newRepo(provider, null).nearby(center, 1000, linkedSetOf("a", "b", "c")).toList()
        assertEquals(3, emissions.size)
        val last = emissions.last()
        assertEquals(30, last.size)
        assertEquals(last.sortedBy { it.distanceMeters }, last)
        assertEquals(30, last.map { it.id }.toSet().size)
    }

    @Test
    fun concurrencyIsBounded() = runTest {
        // In virtual time every category starts at t = 0 and the first ones to get a permit are all
        // inside their delay before any finishes, so the bound is reached exactly.
        assertEquals("ola max", 3, maxInFlight("ola"))
        assertEquals("osm max", 2, maxInFlight("osm"))
    }
}
