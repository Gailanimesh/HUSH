package com.silentzone.ui.map

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.silentzone.data.places.DeletedPlacesStore
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlaceText
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.Suggestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** What the search box says while it has no suggestions to show. */
enum class SearchStatus { Idle, Searching, NoResults, Failed }

/** What the bottom card says about the place under the pin. */
enum class PinLookup { Idle, Finding, Failed }

/**
 * State behind [LocationPicker]. Each concern has one job (search, pin lookup, radius fit); a new
 * request cancels the old one and a generation check drops any late result, so an older response
 * can never overwrite a newer search or pin position. All coroutines run on [scope] (the picker's
 * composition scope), so they stop when the picker closes.
 */
@Stable
class LocationPickerState(
    private val repo: PlacesRepository,
    private val scope: CoroutineScope,
    initial: GeoPoint?,
    initialName: String,
    initialRadius: Float,
    private val radiusRange: ClosedFloatingPointRange<Float>
) {
    var query by mutableStateOf("")
        private set
    var suggestions by mutableStateOf<List<Suggestion>>(emptyList())
        private set
    var searchStatus by mutableStateOf(SearchStatus.Idle)
        private set

    /** The chosen point, under the pin. Null until the user picks something. */
    var center by mutableStateOf(initial)
        private set
    var chosenName by mutableStateOf(initialName.trim())
        private set

    /** A plain sentence such as "Hindu temple in Shivajinagar", or null when unknown. */
    var typeAndArea by mutableStateOf<String?>(null)
        private set
    var lookup by mutableStateOf(PinLookup.Idle)
        private set
    var radius by mutableFloatStateOf(initialRadius.coerceIn(radiusRange))
        private set

    val canConfirm: Boolean get() = center != null

    /** Where the map should be. Follows the map's own idle position so panning is never fought. */
    var camera by mutableStateOf(initial ?: COUNTRY_VIEW)
        private set
    var zoom by mutableDoubleStateOf(if (initial != null) PLACE_ZOOM else COUNTRY_ZOOM)
        private set

    /** Incremented to ask the map to fit the radius circle (see HushMap's fitRequest). */
    var fitRequest by mutableIntStateOf(0)
        private set

    // The point the shown name belongs to (null for a name with no point, such as an editor's name
    // with no saved location). Moving the pin more than NAME_KEPT_WITHIN_METERS from it clears the
    // name at once, so confirming mid-lookup never pairs an old name with new coordinates.
    private var namePoint: GeoPoint? = initial?.takeIf { chosenName.isNotEmpty() }

    // True for a saved name, a tapped label or a chosen suggestion: while the pin stays near its
    // point, lookups only add type and area. Looked-up names are replaced by the next lookup.
    private var nameIsExplicit: Boolean = namePoint != null

    private var suggestJob: Job? = null
    private var reverseJob: Job? = null
    private var fitJob: Job? = null
    private var suggestGeneration = 0
    private var reverseGeneration = 0

    init {
        if (initial != null) lookUp(initial, debounceMs = 0)
    }

    fun onQueryChange(text: String) {
        query = text
        suggestJob?.cancel()
        val generation = ++suggestGeneration
        val q = text.trim()
        if (q.length < MIN_QUERY_LENGTH) {
            suggestJob = null
            suggestions = emptyList()
            searchStatus = SearchStatus.Idle
            return
        }
        searchStatus = SearchStatus.Searching
        suggestJob = scope.launch {
            delay(SUGGEST_DEBOUNCE_MS)
            // The faster provider's answer shows at once; the merged list replaces it when the other answers.
            // The camera biases the search, but only ranks it once a place is known: until then it
            // sits on the country view, and ranking from there would sort by distance from central India.
            val rankFrom = if (center != null) camera else null
            var answered = false
            val outcome = attempt {
                repo.suggestions(q, camera, rankFrom).collect { found ->
                    answered = true
                    if (generation == suggestGeneration) suggestions = found
                }
            }
            // A search that fails without any answer says so; a list already shown stays.
            if (generation != suggestGeneration) return@launch
            if (outcome.isFailure && !answered) suggestions = emptyList()
            searchStatus = when {
                suggestions.isNotEmpty() -> SearchStatus.Idle
                outcome.isFailure -> SearchStatus.Failed
                else -> SearchStatus.NoResults
            }
        }
    }

    fun onSuggestionChosen(s: Suggestion) {
        clearSearch()
        val lat = s.latitude
        val lng = s.longitude
        val hasPoint = lat != null && lng != null
        if (lat != null && lng != null) {
            choose(GeoPoint(lat, lng), s.primary.trim(), describe(null, s.secondary))
        }
        val generation = beginLookup()
        reverseJob = scope.launch {
            val outcome = attempt { repo.resolve(s) }
            if (generation != reverseGeneration) return@launch
            val place = outcome.getOrNull()
            if (place != null) {
                val point = GeoPoint(place.latitude, place.longitude)
                val name = place.name.trim().ifEmpty { s.primary.trim() }
                val here = center
                if (here != null && metersBetween(here, point) < SAME_SPOT_METERS) {
                    chosenName = name
                    namePoint = here
                    nameIsExplicit = true
                    typeAndArea = describe(place)
                } else {
                    choose(point, name, describe(place))
                }
                lookup = PinLookup.Idle
            } else {
                // The suggestion's own name and area already describe the pin when it had a point.
                lookup = if (outcome.isFailure && hasPoint) PinLookup.Failed else PinLookup.Idle
            }
        }
    }

    fun onCameraIdle(point: GeoPoint) {
        camera = point
        val here = center
        if (here == null) {
            // The map settling on the country view when it opens is not a choice.
            if (metersBetween(point, COUNTRY_VIEW) < SAME_SPOT_METERS) return
        } else if (metersBetween(here, point) < SAME_SPOT_METERS) {
            return // the camera came to rest where the picker put it
        }
        movePin(point)
        lookUp(point, PLACE_AT_DEBOUNCE_MS)
    }

    fun onPoiTap(name: String, point: GeoPoint) {
        clearSearch()
        choose(point, PlaceText.decodeEntities(name).trim(), null)
        lookUp(point, debounceMs = 0)
    }

    fun onRadiusChange(value: Float) {
        if (value.isNaN()) return
        val clamped = value.coerceIn(radiusRange)
        if (clamped == radius) return
        radius = clamped
        fitJob?.cancel()
        // Before a place is chosen there is no circle worth fitting; the country view stays put.
        if (center == null) return
        fitJob = scope.launch {
            delay(FIT_DEBOUNCE_MS)
            fitRequest++
        }
    }

    fun onMyLocation(point: GeoPoint) {
        camera = point
        zoom = PLACE_ZOOM
        val here = center
        if (here != null && metersBetween(here, point) < SAME_SPOT_METERS) return
        movePin(point)
        lookUp(point, debounceMs = 0)
    }

    private fun choose(point: GeoPoint, name: String, detail: String?) {
        center = point
        camera = point
        chosenName = name
        namePoint = point
        nameIsExplicit = true
        typeAndArea = detail
        fitJob?.cancel()
        fitRequest++
    }

    private fun movePin(point: GeoPoint) {
        center = point
        typeAndArea = null
        val owner = namePoint
        if (owner != null && metersBetween(owner, point) > NAME_KEPT_WITHIN_METERS) {
            chosenName = ""
            namePoint = null
            nameIsExplicit = false
        }
    }

    private fun clearSearch() {
        suggestJob?.cancel()
        suggestJob = null
        suggestGeneration++
        query = ""
        suggestions = emptyList()
        searchStatus = SearchStatus.Idle
    }

    private fun beginLookup(): Int {
        reverseJob?.cancel()
        lookup = PinLookup.Finding
        return ++reverseGeneration
    }

    private fun lookUp(point: GeoPoint, debounceMs: Long) {
        val generation = beginLookup()
        reverseJob = scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            val outcome = attempt { repo.placeAt(point) }
            if (generation != reverseGeneration) return@launch
            val place = outcome.getOrNull()
            if (place != null) {
                if (!nameIsExplicit) {
                    chosenName = place.name.trim()
                    namePoint = point
                }
                // The nearest feature may be another place than the one named (a tapped label, a saved
                // name), so its type is only shown when it names the same place.
                typeAndArea = if (sameName(place.name, chosenName)) describe(place) else describe(null, place.area)
                lookup = PinLookup.Idle
            } else {
                if (!nameIsExplicit) {
                    chosenName = ""
                    namePoint = null
                }
                typeAndArea = null
                lookup = if (outcome.isFailure) PinLookup.Failed else PinLookup.Idle
            }
        }
    }

    private fun sameName(a: String, b: String): Boolean =
        DeletedPlacesStore.normalize(a) == DeletedPlacesStore.normalize(b)

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    companion object {
        /** India, seen whole; shown when there is no saved point and no current location. */
        val COUNTRY_VIEW = GeoPoint(22.0, 79.0)
        const val COUNTRY_ZOOM = 4.0
        const val PLACE_ZOOM = 16.0

        private const val MIN_QUERY_LENGTH = 2
        private const val SUGGEST_DEBOUNCE_MS = 300L
        private const val PLACE_AT_DEBOUNCE_MS = 400L
        private const val FIT_DEBOUNCE_MS = 250L
        private const val SAME_SPOT_METERS = 2.0
        private const val NAME_KEPT_WITHIN_METERS = 30.0

        private fun describe(place: Place): String? = describe(place.typeLabel, place.area)

        /** "Hindu temple in Shivajinagar", or whichever half is known. Never a "type · area" string. */
        internal fun describe(type: String?, area: String?): String? {
            val t = type?.trim()?.takeIf { it.isNotEmpty() }
            val a = area?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                t != null && a != null -> "$t in $a"
                else -> t ?: a
            }
        }

        internal fun metersBetween(a: GeoPoint, b: GeoPoint): Double {
            val lat1 = Math.toRadians(a.latitude)
            val lat2 = Math.toRadians(b.latitude)
            val dLat = lat2 - lat1
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }

        private const val EARTH_RADIUS_METERS = 6_371_000.0
    }
}
