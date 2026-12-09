package com.silentzone.places

import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.GeocoderPlacesProvider
import com.silentzone.data.places.GeocoderPlacesProvider.Found
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.PlacesProvider
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.Suggestion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Search through the phone's own geocoder, next to (or instead of) the map providers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class PhoneSearchTest {

    private val here = GeoPoint(12.97, 77.59)

    private fun found(
        feature: String?,
        street: String? = null,
        sub: String? = null,
        town: String? = "Bengaluru",
        lat: Double = 12.95,
        lon: Double = 77.58
    ) = Found(feature, street, sub, town, "Karnataka", null, lat, lon)

    private class FakeLookup(
        val byName: List<Found> = emptyList(),
        val byPoint: List<Found> = emptyList(),
        val failure: PlacesException? = null
    ) : GeocoderPlacesProvider.GeoLookup {
        override suspend fun byName(query: String, near: GeoPoint?, max: Int): List<Found> {
            failure?.let { throw it }
            return byName
        }
        override suspend fun byPoint(point: GeoPoint): List<Found> {
            failure?.let { throw it }
            return byPoint
        }
    }

    /** A map provider whose search and pin lookup answer after [latencyMs] or fail with [failure]. */
    private class FakeProvider(
        override val id: String,
        private val names: List<String> = emptyList(),
        private val failure: PlacesException? = null,
        private val latencyMs: Long = 0,
        private val pin: Place? = null
    ) : PlacesProvider {
        override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> = emptyList()
        override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
            if (latencyMs > 0) delay(latencyMs)
            failure?.let { throw it }
            return names.mapIndexed { i, n -> Suggestion("$id:$i", n, null, 12.9 + i * 0.01, 77.5) }
        }
        override suspend fun resolve(suggestion: Suggestion): Place? = null
        override suspend fun placeAt(point: GeoPoint): Place? {
            failure?.let { throw it }
            return pin
        }
    }

    @Test
    fun aHouseNumberIsNotAName() {
        assertEquals("MG Road", GeocoderPlacesProvider.nameOf(found("12", street = "MG Road")))
        assertEquals("Shivajinagar", GeocoderPlacesProvider.nameOf(found("560001", sub = "Shivajinagar")))
        assertEquals("Lalbagh Botanical Garden", GeocoderPlacesProvider.nameOf(found("Lalbagh Botanical Garden")))
        assertEquals("Inner Ring Road", GeocoderPlacesProvider.nameOf(found("H2VQ+6J6", street = "Inner Ring Road")))
        assertEquals("East Nada", GeocoderPlacesProvider.nameOf(found("H2VQ+6J6 Guruvayur", sub = "East Nada")))
    }

    @Test
    fun aKindOnlyNameTakesTheSearchedName() {
        assertEquals("Guruvayur Temple", GeocoderPlacesProvider.named("Temple", "guruvayur temple"))
        assertEquals("Guruvayur Sree Krishna Temple", GeocoderPlacesProvider.named("Guruvayur Sree Krishna Temple", "guruvayur temple"))
        assertEquals("Lalbagh", GeocoderPlacesProvider.named("Lalbagh", "lalbagh"))
        assertEquals("Cubbon Park", GeocoderPlacesProvider.named("Cubbon Park", "park near me"))
    }

    @Test
    fun theAreaLeavesOutTheName() {
        val f = found("Indiranagar", sub = "Indiranagar")
        assertEquals("Bengaluru", GeocoderPlacesProvider.areaOf(f, "Indiranagar"))
        assertEquals("Jayanagar, Bengaluru", GeocoderPlacesProvider.areaOf(found("Lalbagh", sub = "Jayanagar"), "Lalbagh"))
    }

    @Test
    fun suggestionsCarryTheirPointAndResolveToIt() = runTest {
        val phone = GeocoderPlacesProvider(FakeLookup(byName = listOf(found("Lalbagh", sub = "Jayanagar"))))
        val s = phone.suggest("lalbagh", here).single()
        assertEquals("Lalbagh", s.primary)
        assertEquals("Jayanagar, Bengaluru", s.secondary)
        val place = phone.resolve(s)!!
        assertEquals(12.95, place.latitude, 0.0)
        assertEquals("Lalbagh", place.name)
    }

    @Test
    fun searchShowsThePhonesAnswerWhilePhotonHangsThenFails() = runTest {
        val photon = FakeProvider("osm", failure = PlacesException(PlacesException.Kind.UNAVAILABLE), latencyMs = 10_000)
        val phone = GeocoderPlacesProvider(FakeLookup(byName = listOf(found("Lalbagh"))))
        val repo = PlacesRepository(photon, null, mergeDispatcher = StandardTestDispatcher(testScheduler), phoneSearch = phone)
        val emissions = repo.suggestions("lalbagh", here).toList()
        // One list, from the phone, and no failure although Photon failed.
        assertEquals(listOf(listOf("Lalbagh")), emissions.map { list -> list.map { it.primary } })
    }

    @Test
    fun searchMergesPhotonAndThePhoneDroppingTheSamePlace() = runTest {
        val photon = FakeProvider("osm", names = listOf("Lalbagh Botanical Garden"), latencyMs = 500)
        val phone = GeocoderPlacesProvider(
            FakeLookup(byName = listOf(found("Lalbagh Botanical Garden", lat = 12.9, lon = 77.5), found("Lalbagh Road")))
        )
        val repo = PlacesRepository(photon, null, mergeDispatcher = StandardTestDispatcher(testScheduler), phoneSearch = phone)
        val last = repo.suggestions("lalbagh", here).toList().last()
        assertEquals(listOf("Lalbagh Botanical Garden", "Lalbagh Road"), last.map { it.primary }.sorted())
        // Photon's copy is kept: it is the earlier source.
        assertEquals("osm:0", last.first { it.primary == "Lalbagh Botanical Garden" }.id)
    }

    @Test(expected = PlacesException::class)
    fun searchFailsWhenEverySourceFails() = runTest {
        val down = PlacesException(PlacesException.Kind.UNAVAILABLE)
        val repo = PlacesRepository(
            FakeProvider("osm", failure = down),
            null,
            mergeDispatcher = StandardTestDispatcher(testScheduler),
            phoneSearch = GeocoderPlacesProvider(FakeLookup(failure = down))
        )
        repo.suggestions("lalbagh", here).toList()
    }

    @Test
    fun thePhoneNamesThePinWhenPhotonIsDown() = runTest {
        val repo = PlacesRepository(
            FakeProvider("osm", failure = PlacesException(PlacesException.Kind.UNAVAILABLE)),
            null,
            mergeDispatcher = StandardTestDispatcher(testScheduler),
            phoneSearch = GeocoderPlacesProvider(FakeLookup(byPoint = listOf(found("Cubbon Park"))))
        )
        assertEquals("Cubbon Park", repo.placeAt(here)?.name)
    }

    @Test(expected = PlacesException::class)
    fun offlineIsNotHandedToThePhone() = runTest {
        val repo = PlacesRepository(
            FakeProvider("osm", failure = PlacesException(PlacesException.Kind.OFFLINE)),
            null,
            mergeDispatcher = StandardTestDispatcher(testScheduler),
            phoneSearch = GeocoderPlacesProvider(FakeLookup(byPoint = listOf(found("Cubbon Park"))))
        )
        repo.placeAt(here)
    }

    @Test
    fun aPhoneSuggestionResolvesThroughThePhone() = runTest {
        val repo = PlacesRepository(
            FakeProvider("osm", failure = PlacesException(PlacesException.Kind.UNAVAILABLE)),
            null,
            mergeDispatcher = StandardTestDispatcher(testScheduler),
            phoneSearch = GeocoderPlacesProvider(FakeLookup())
        )
        val s = Suggestion(GeocoderPlacesProvider.PREFIX + "12.95000,77.58000:lalbagh", "Lalbagh", null, 12.95, 77.58)
        assertEquals("Lalbagh", repo.resolve(s)?.name)
        assertNull(repo.resolve(s.copy(id = "osm:node/1")))
    }
}
