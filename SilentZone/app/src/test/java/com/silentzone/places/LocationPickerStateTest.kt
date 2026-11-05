package com.silentzone.places

import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.PlacesProvider
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.Suggestion
import com.silentzone.ui.map.LocationPickerState
import com.silentzone.ui.map.PinLookup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class LocationPickerStateTest {

    private val pointA = GeoPoint(12.9716, 77.5946)
    private val pointB = GeoPoint(12.9800, 77.6100)
    private val india = GeoPoint(22.0, 79.0)

    private fun place(name: String, at: GeoPoint, type: String = "Hindu temple", area: String? = "Shivajinagar") =
        Place(id = "osm:$name", name = name, category = null, typeLabel = type, area = area, latitude = at.latitude, longitude = at.longitude)

    /** Records every call with the virtual time it was made; delays finish even if the caller moved on. */
    private class FakeProvider(override val id: String = "osm", private val now: () -> Long) : PlacesProvider {
        val suggestCalls = mutableListOf<Pair<String, Long>>()
        val suggestNear = mutableListOf<GeoPoint?>()
        val placeAtCalls = mutableListOf<Pair<GeoPoint, Long>>()
        var suggestDelay: (String) -> Long = { 0L }
        var suggestResult: (String) -> List<Suggestion> = { listOf(Suggestion("id-$it", it, "Area of $it", 12.95, 77.6)) }
        var suggestFails: (String) -> Boolean = { false }
        var placeAtDelay: (GeoPoint) -> Long = { 0L }
        var placeAtResult: (GeoPoint) -> Place? = { null }
        var placeAtFails = false
        var resolveResult: (Suggestion) -> Place? = { null }

        override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> = emptyList()

        override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
            suggestCalls += query to now()
            suggestNear += near
            settle(suggestDelay(query))
            if (suggestFails(query)) throw PlacesException(PlacesException.Kind.UNAVAILABLE)
            return suggestResult(query)
        }

        override suspend fun resolve(suggestion: Suggestion): Place? = resolveResult(suggestion)

        override suspend fun placeAt(point: GeoPoint): Place? {
            placeAtCalls += point to now()
            settle(placeAtDelay(point))
            if (placeAtFails) throw PlacesException(PlacesException.Kind.UNAVAILABLE)
            return placeAtResult(point)
        }

        // Like a network read already under way: it completes even after the caller is cancelled.
        private suspend fun settle(ms: Long) {
            if (ms > 0) withContext(NonCancellable) { delay(ms) }
        }
    }

    private fun TestScope.fake(id: String = "osm") = FakeProvider(id) { testScheduler.currentTime }

    // The state runs on the test scope itself (not backgroundScope) so advanceUntilIdle drives its
    // debounces and lookups in virtual time.
    private fun TestScope.newState(
        provider: FakeProvider,
        scope: CoroutineScope = this,
        initial: GeoPoint? = null,
        initialName: String = "",
        initialRadius: Float = 150f,
        range: ClosedFloatingPointRange<Float> = 100f..1000f,
        fallback: FakeProvider? = null
    ) = LocationPickerState(
        repo = PlacesRepository(primary = provider, fallback = fallback, mergeDispatcher = StandardTestDispatcher(testScheduler)),
        scope = scope,
        initial = initial,
        initialName = initialName,
        initialRadius = initialRadius,
        radiusRange = range
    )

    @Test
    fun suggestionsDebounced300ms() = runTest {
        val provider = fake()
        val state = newState(provider)

        state.onQueryChange("te")
        advanceTimeBy(100)
        state.onQueryChange("tem")
        advanceTimeBy(100)
        state.onQueryChange("temp") // t = 200
        advanceTimeBy(299)
        runCurrent()
        assertEquals(emptyList<Pair<String, Long>>(), provider.suggestCalls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("temp" to 500L), provider.suggestCalls)
        assertEquals(listOf("temp"), state.suggestions.map { it.primary })

        advanceUntilIdle()
        assertEquals(1, provider.suggestCalls.size)
    }

    @Test
    fun newerQueryCancelsOlder() = runTest {
        val provider = fake()
        provider.suggestDelay = { if (it == "church") 1_000L else 50L }
        val state = newState(provider)

        state.onQueryChange("church")
        advanceTimeBy(400) // first lookup started at 300 and is still running
        runCurrent()
        state.onQueryChange("church street")
        advanceUntilIdle() // second finishes at 750, first would finish at 1300

        assertEquals(listOf("church", "church street"), provider.suggestCalls.map { it.first })
        assertEquals(listOf("church street"), state.suggestions.map { it.primary })
        assertEquals("church street", state.query)
    }

    @Test
    fun blankOrShortQueryClearsSuggestions() = runTest {
        val provider = fake()
        val state = newState(provider)

        state.onQueryChange("")
        advanceUntilIdle()
        assertTrue(state.suggestions.isEmpty())
        state.onQueryChange("a")
        advanceUntilIdle()
        assertTrue(state.suggestions.isEmpty())
        assertEquals(0, provider.suggestCalls.size)

        // A pending lookup is dropped when the query becomes too short.
        state.onQueryChange("temple")
        advanceTimeBy(100)
        state.onQueryChange("t")
        advanceUntilIdle()
        assertTrue(state.suggestions.isEmpty())
        assertEquals(0, provider.suggestCalls.size)

        // Results already shown are cleared.
        state.onQueryChange("temple")
        advanceUntilIdle()
        assertEquals(1, state.suggestions.size)
        state.onQueryChange("  ")
        assertTrue(state.suggestions.isEmpty())
        advanceUntilIdle()
        assertEquals(1, provider.suggestCalls.size)
    }

    /**
     * Ola answers 300 ms after it is asked and Photon 3 s after, each with one suggestion named
     * after the query. Photon's is the nearer of the two to the country view and to [pointA], so
     * a merged list ranked from either puts it first; unranked, Ola's comes first.
     */
    private fun TestScope.olaAndPhoton(): Pair<FakeProvider, FakeProvider> {
        val ola = fake("ola")
        val photon = fake()
        ola.suggestDelay = { 300L }
        photon.suggestDelay = { 3_000L }
        ola.suggestResult = { listOf(Suggestion("ola:$it", "Ola $it", null, india.latitude + 0.05, india.longitude)) }
        photon.suggestResult = { listOf(Suggestion("osm:$it", "Photon $it", null, india.latitude + 0.01, india.longitude)) }
        return ola to photon
    }

    @Test
    fun suggestionsUpdateWhenTheSlowerSideArrives() = runTest {
        val (ola, photon) = olaAndPhoton()
        val state = newState(ola, fallback = photon)

        state.onQueryChange("st mary") // asked at 300; Ola answers at 600, Photon at 3300
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("ola:st mary"), state.suggestions.map { it.id })

        advanceTimeBy(2_699)
        runCurrent()
        assertEquals(listOf("ola:st mary"), state.suggestions.map { it.id })

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("ola:st mary", "osm:st mary"), state.suggestions.map { it.id })

        advanceUntilIdle()
        assertEquals(listOf("st mary" to 300L), ola.suggestCalls)
        assertEquals(listOf("st mary" to 300L), photon.suggestCalls)
    }

    @Test
    fun olderQueryNeverOverwritesNewer() = runTest {
        val (ola, photon) = olaAndPhoton()
        val state = newState(ola, fallback = photon)

        state.onQueryChange("st m") // asked at 300; Ola answers at 600, Photon would at 3300
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("ola:st m"), state.suggestions.map { it.id })

        advanceTimeBy(2_400)
        state.onQueryChange("st mary") // t = 3000; asked at 3300, Ola answers at 3600, Photon at 6300
        advanceTimeBy(300)
        runCurrent() // t = 3300: Photon's answer for "st m" lands now and must be dropped
        assertEquals(listOf("ola:st m"), state.suggestions.map { it.id })

        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("ola:st mary"), state.suggestions.map { it.id })

        advanceUntilIdle()
        assertEquals(listOf("ola:st mary", "osm:st mary"), state.suggestions.map { it.id })
        assertEquals(listOf("st m" to 300L, "st mary" to 3_300L), photon.suggestCalls)
    }

    @Test
    fun searchThatFailsOnBothSidesShowsNothing() = runTest {
        val (ola, photon) = olaAndPhoton()
        ola.suggestFails = { it == "st marx" }
        photon.suggestFails = { it == "st marx" }
        val state = newState(ola, fallback = photon)

        state.onQueryChange("st mary")
        advanceUntilIdle()
        assertEquals(listOf("ola:st mary", "osm:st mary"), state.suggestions.map { it.id })

        state.onQueryChange("st marx")
        advanceUntilIdle()
        assertTrue(state.suggestions.isEmpty())
    }

    @Test
    fun withoutALocationSuggestionsAreNotRankedFromTheCountryView() = runTest {
        val (ola, photon) = olaAndPhoton()
        val state = newState(ola, fallback = photon, initial = null)

        // Ranked from the country view, Photon's would come first; with no place known, providers' order.
        state.onQueryChange("st mary")
        advanceUntilIdle()
        assertEquals(listOf("ola:st mary", "osm:st mary"), state.suggestions.map { it.id })
        // The providers are still asked near the camera.
        assertEquals(listOf<GeoPoint?>(india), ola.suggestNear)
        assertEquals(listOf<GeoPoint?>(india), photon.suggestNear)

        // Once the pin is placed, the camera ranks the list.
        state.onCameraIdle(pointA)
        state.onQueryChange("st marys")
        advanceUntilIdle()
        assertEquals(listOf("osm:st marys", "ola:st marys"), state.suggestions.map { it.id })
        assertEquals(listOf<GeoPoint?>(india, pointA), ola.suggestNear)
    }

    @Test
    fun atARealPlaceSuggestionsAreRankedFromTheCamera() = runTest {
        val (ola, photon) = olaAndPhoton()
        val state = newState(ola, fallback = photon, initial = pointA, initialName = "Office")

        state.onQueryChange("st mary")
        advanceUntilIdle()
        assertEquals(listOf("osm:st mary", "ola:st mary"), state.suggestions.map { it.id })
        assertEquals(listOf<GeoPoint?>(pointA), ola.suggestNear)
    }

    @Test
    fun reverseLookupDebounced400ms() = runTest {
        val provider = fake()
        val state = newState(provider)

        state.onCameraIdle(pointA)
        advanceTimeBy(100)
        state.onCameraIdle(pointB) // t = 100
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, provider.placeAtCalls.size)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(pointB to 500L), provider.placeAtCalls)
        advanceUntilIdle()
        assertEquals(1, provider.placeAtCalls.size)
        assertEquals(pointB, state.center)
    }

    @Test
    fun staleReverseLookupIsDropped() = runTest {
        val provider = fake()
        provider.placeAtDelay = { if (it == pointA) 1_000L else 0L }
        provider.placeAtResult = { if (it == pointA) place("Temple A", pointA) else place("Library B", pointB, "Library", "Indiranagar") }
        val state = newState(provider)

        state.onCameraIdle(pointA)
        advanceTimeBy(500) // lookup for A started at 400, finishes at 1400
        runCurrent()
        assertEquals(PinLookup.Finding, state.lookup)
        state.onCameraIdle(pointB)
        advanceUntilIdle()

        assertEquals(listOf(pointA, pointB), provider.placeAtCalls.map { it.first })
        assertEquals("Library B", state.chosenName)
        assertEquals("Library in Indiranagar", state.typeAndArea)
        assertEquals(pointB, state.center)
        assertEquals(PinLookup.Idle, state.lookup)
    }

    @Test
    fun poiTapKeepsTypeOnlyWhenLookupMatchesTheTappedPlace() = runTest {
        val poi = GeoPoint(12.9716, 77.5946)

        val other = fake()
        other.placeAtResult = { place("Senzone Hospital", it, "Airport", "Ashok Nagar, Bengaluru") }
        val mismatched = newState(other)
        mismatched.onPoiTap("JW Marriott Hotel Bengaluru", poi)
        advanceUntilIdle()
        assertEquals("JW Marriott Hotel Bengaluru", mismatched.chosenName)
        assertEquals("Ashok Nagar, Bengaluru", mismatched.typeAndArea)

        val same = fake()
        same.placeAtResult = { place("jw marriott hotel  bengaluru", it, "Hotel", "Ashok Nagar, Bengaluru") }
        val matched = newState(same)
        matched.onPoiTap("JW Marriott Hotel Bengaluru", poi)
        advanceUntilIdle()
        assertEquals("Hotel in Ashok Nagar, Bengaluru", matched.typeAndArea)
    }

    @Test
    fun savedNameShowsTypeOnlyWhenLookupNamesTheSamePlace() = runTest {
        val provider = fake()
        provider.placeAtResult = { place("Senzone Hospital", it, "Hospital", "Ashok Nagar") }
        val state = newState(provider, initial = pointA, initialName = "Mount Carmel")
        advanceUntilIdle()
        assertEquals("Mount Carmel", state.chosenName)
        assertEquals("Ashok Nagar", state.typeAndArea)
    }

    @Test
    fun poiTapThenSmallPanStillRequiresNameMatchForType() = runTest {
        val provider = fake()
        provider.placeAtResult = { place("Senzone Hospital", it, "Hospital", "Ashok Nagar") }
        val state = newState(provider)
        state.onPoiTap("JW Marriott Hotel Bengaluru", pointA)
        advanceUntilIdle()
        val nearby = GeoPoint(pointA.latitude + 0.0001, pointA.longitude) // about 11 m
        state.onCameraIdle(nearby)
        advanceUntilIdle()
        assertEquals("JW Marriott Hotel Bengaluru", state.chosenName)
        assertEquals("Ashok Nagar", state.typeAndArea)
    }

    @Test
    fun tappedNameWithNoLookupResultKeepsNameAndHasNoTypeLine() = runTest {
        val state = newState(fake())
        state.onPoiTap("JW Marriott Hotel Bengaluru", pointA)
        advanceUntilIdle()
        assertEquals("JW Marriott Hotel Bengaluru", state.chosenName)
        assertNull(state.typeAndArea)
    }

    @Test
    fun poiNamesAreEntityDecoded() = runTest {
        val state = newState(fake())
        state.onPoiTap("A &amp; B", pointA)
        assertEquals("A & B", state.chosenName)
    }

    @Test
    fun poiTapAppliesNameImmediately() = runTest {
        val provider = fake()
        val poi = GeoPoint(13.0098, 77.5511)
        provider.placeAtDelay = { 500L }
        provider.placeAtResult = { place("Sri Radha Krishna Temple", it, "Hindu temple", "Rajajinagar") }
        val state = newState(provider)
        val fitsBefore = state.fitRequest

        state.onPoiTap("ISKCON", poi)
        assertEquals("ISKCON", state.chosenName)
        assertEquals(poi, state.center)
        assertTrue(state.canConfirm)
        assertTrue(state.fitRequest > fitsBefore)

        runCurrent()
        assertEquals(1, provider.placeAtCalls.size)
        assertEquals("ISKCON", state.chosenName)
        assertNull(state.typeAndArea)

        advanceUntilIdle()
        assertEquals("ISKCON", state.chosenName)
        assertEquals("Rajajinagar", state.typeAndArea) // lookup named a different place: area only

        // The camera settling on the tapped point is not a new pin position.
        state.onCameraIdle(poi)
        advanceUntilIdle()
        assertEquals(1, provider.placeAtCalls.size)
        assertEquals("ISKCON", state.chosenName)
    }

    @Test
    fun cannotConfirmWithoutALocation() = runTest {
        val provider = fake()
        val state = newState(provider, initial = null)
        assertFalse(state.canConfirm)
        assertNull(state.center)
        assertEquals(india, state.camera)

        // The map settling on the country view when it opens is not a choice.
        state.onCameraIdle(india)
        advanceUntilIdle()
        assertFalse(state.canConfirm)

        state.onCameraIdle(pointA)
        assertTrue(state.canConfirm)

        val other = newState(provider, initial = null)
        assertFalse(other.canConfirm)
        other.onMyLocation(pointB)
        assertTrue(other.canConfirm)
        assertEquals(pointB, other.center)
        advanceUntilIdle()

        val editing = newState(provider, initial = pointA, initialName = "Office")
        assertTrue(editing.canConfirm)
        advanceUntilIdle()
    }

    @Test
    fun radiusClampedToRange() = runTest {
        val provider = fake()
        val zone = newState(provider, initialRadius = 50f, range = 100f..1000f)
        assertEquals(100f, zone.radius)
        zone.onRadiusChange(5_000f)
        assertEquals(1000f, zone.radius)
        zone.onRadiusChange(250f)
        assertEquals(250f, zone.radius)

        val trip = newState(provider, initialRadius = 4_000f, range = 200f..3000f)
        assertEquals(3000f, trip.radius)
        trip.onRadiusChange(150f)
        assertEquals(200f, trip.radius)
        advanceUntilIdle()
    }

    @Test
    fun radiusFitIsDebounced() = runTest {
        val provider = fake()
        val state = newState(provider, initial = pointA)
        val start = state.fitRequest

        state.onRadiusChange(200f)
        advanceTimeBy(100)
        state.onRadiusChange(300f)
        advanceTimeBy(100)
        state.onRadiusChange(400f) // t = 200
        advanceTimeBy(249)
        runCurrent()
        assertEquals(start, state.fitRequest)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(start + 1, state.fitRequest)
        advanceUntilIdle()
        assertEquals(start + 1, state.fitRequest)
    }

    @Test
    fun choosingASuggestionPlacesThePinAndClearsTheSearch() = runTest {
        val provider = fake()
        val target = GeoPoint(12.9719, 77.5937)
        provider.resolveResult = { place("St. Mary's Basilica", target, "Church", "Shivajinagar") }
        val state = newState(provider)

        state.onQueryChange("st mary")
        advanceUntilIdle()
        val chosen = Suggestion("s1", "St. Mary's Basilica", "Shivajinagar", target.latitude, target.longitude)
        val fitsBefore = state.fitRequest
        state.onSuggestionChosen(chosen)

        assertEquals(target, state.center)
        assertEquals(target, state.camera)
        assertEquals("St. Mary's Basilica", state.chosenName)
        assertEquals("", state.query)
        assertTrue(state.suggestions.isEmpty())
        assertTrue(state.fitRequest > fitsBefore)

        advanceUntilIdle()
        assertEquals("Church in Shivajinagar", state.typeAndArea)
        assertEquals(0, provider.placeAtCalls.size)
    }

    @Test
    fun emptyOrFailedLookupNeverBlocksConfirming() = runTest {
        val provider = fake()
        val state = newState(provider)

        state.onCameraIdle(pointA)
        advanceUntilIdle()
        assertEquals("", state.chosenName) // shown as "Unnamed spot"
        assertNull(state.typeAndArea)
        assertEquals(PinLookup.Idle, state.lookup)
        assertTrue(state.canConfirm)

        provider.placeAtFails = true
        state.onCameraIdle(pointB)
        advanceUntilIdle()
        assertEquals(PinLookup.Failed, state.lookup)
        assertTrue(state.canConfirm)
        assertEquals(pointB, state.center)
    }

    @Test
    fun movingFarFromANamedPlaceTakesTheNewName() = runTest {
        val provider = fake()
        val pointC = GeoPoint(12.9507, 77.5848) // Lalbagh, ~3 km from B
        val nudge = GeoPoint(pointB.latitude + 0.00009, pointB.longitude) // ~10 m from B
        provider.placeAtResult = {
            if (it == pointC) place("Lalbagh", it, "Garden", "Mavalli") else place("Cubbon Park", it, "Park", "Ambedkar Veedhi")
        }
        val state = newState(provider, initial = pointA, initialName = "Office")
        advanceUntilIdle()
        // The saved name is kept at its own point; the lookup names another place, so only its area shows.
        assertEquals("Office", state.chosenName)
        assertEquals("Ambedkar Veedhi", state.typeAndArea)

        // An explicit name is dropped as soon as the pin moves away, before the lookup answers,
        // so confirming mid-lookup can't pair "Office" with the new coordinates.
        state.onCameraIdle(pointB) // ~1.8 km away
        assertEquals("", state.chosenName)
        assertTrue(state.canConfirm)
        advanceUntilIdle()
        assertEquals("Cubbon Park", state.chosenName)

        // A looked-up name survives a small nudge while the next lookup runs...
        state.onCameraIdle(nudge)
        assertEquals("Cubbon Park", state.chosenName)
        advanceUntilIdle()
        assertEquals("Cubbon Park", state.chosenName)

        // ...and is dropped at once when the pin moves far.
        state.onCameraIdle(pointC)
        assertEquals("", state.chosenName)
        advanceUntilIdle()
        assertEquals("Lalbagh", state.chosenName)
    }

    @Test
    fun movingFarFromAChosenSuggestionClearsItsNameAtOnce() = runTest {
        val provider = fake()
        val iskcon = GeoPoint(13.0098, 77.5511)
        provider.placeAtDelay = { 1_000L }
        provider.placeAtResult = { place("Cubbon Park", it, "Park", "Ambedkar Veedhi") }
        val state = newState(provider)

        state.onSuggestionChosen(Suggestion("s1", "ISKCON", "Rajajinagar", iskcon.latitude, iskcon.longitude))
        advanceUntilIdle()
        assertEquals("ISKCON", state.chosenName)

        state.onCameraIdle(pointB) // several km away; the lookup will take 1.4 s
        advanceTimeBy(500)
        runCurrent()
        assertEquals(PinLookup.Finding, state.lookup)
        assertEquals("", state.chosenName)
        advanceUntilIdle()
        assertEquals("Cubbon Park", state.chosenName)
    }

    @Test
    fun radiusChangeBeforeChoosingDoesNotFit() = runTest {
        val provider = fake()
        val state = newState(provider, initial = null)
        val start = state.fitRequest

        state.onRadiusChange(500f)
        advanceUntilIdle()
        assertEquals(500f, state.radius)
        assertEquals(start, state.fitRequest)

        state.onCameraIdle(pointA)
        advanceUntilIdle()
        state.onRadiusChange(600f)
        advanceUntilIdle()
        assertEquals(start + 1, state.fitRequest)
    }
}
