package com.silentzone.places

import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.PlacesProvider
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.Suggestion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
        override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
            calls++
            return onNearby(category)
        }
        override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
            calls++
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
        val b = (0 until 40).map { place("b-$it", "B $it", 12.0 + (it + 1) * 0.0003 + 0.0001) } +
            place("a-0", "A 0 again", 12.02) +
            place("b-cafe", "Cafe X", 12.0005 + 0.00027)
        val provider = FakeProvider("osm", onNearby = { if (it == "a") a else b })
        val repo = newRepo(provider, null)

        val emissions = repo.nearby(center, 1000, setOf("a", "b")).toList()

        assertEquals(2, emissions.size)
        val last = emissions.last()
        assertEquals(60, last.size)
        assertEquals(last.size, last.map { it.id }.toSet().size)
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
        val fallback = FakeProvider("osm", onNearby = { listOf(place("o1", "Osm", 12.001)) })
        val repo = newRepo(primary, fallback)
        try {
            repo.nearby(center, 1000, setOf("x")).toList()
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.OFFLINE, e.kind)
        }
        try {
            repo.suggest("q", null)
            fail("expected exception")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.OFFLINE, e.kind)
        }
        assertEquals(0, fallback.calls)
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
        val ola = maxInFlight("ola")
        val osm = maxInFlight("osm")
        assertTrue("ola max=$ola", ola in 2..3)
        assertEquals("osm max", 2, osm)
    }
}
