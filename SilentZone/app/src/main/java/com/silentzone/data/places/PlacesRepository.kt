package com.silentzone.data.places

import android.content.Context
import android.location.Location
import com.silentzone.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Sits between the UI and the providers: picks the provider, falls back per call
 * (QUOTA / UNAVAILABLE only) and streams merged Nearby results.
 */
class PlacesRepository(
    private val primary: PlacesProvider,
    private val fallback: PlacesProvider?,
    private val isHidden: (Place) -> Boolean = { false },
    private val mergeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** The phone's own geocoder: searched alongside the others, and names a pin when they fail. */
    private val phoneSearch: PlacesProvider? = null
) {
    val usingOla: Boolean get() = primary.id == "ola"

    fun nearby(center: GeoPoint, radiusMeters: Int, categories: Set<String>): Flow<List<Place>> = channelFlow {
        val semaphore = Semaphore(if (usingOla) 3 else 2)
        // The OSM fallback asks Photon, then Overpass when Photon fails: free public services
        // (Overpass allows two queries at a time per client), so the fallback gets its own bound.
        val fallbackGate = Semaphore(2)
        val mutex = Mutex()
        val merged = MergeBuffer()
        var failures = 0
        var firstFailure: PlacesException? = null

        coroutineScope {
            for (category in categories) {
                launch {
                    val found = try {
                        semaphore.withPermit {
                            withFallback(fallbackGate) { it.nearby(center, radiusMeters, category) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: PlacesException) {
                        mutex.withLock {
                            failures++
                            if (firstFailure == null) firstFailure = e
                        }
                        return@launch
                    }
                    // Sending under the lock keeps emissions in merge order.
                    mutex.withLock {
                        merged.add(found, center)
                        send(merged.snapshot())
                    }
                }
            }
        }
        if (categories.isNotEmpty() && failures == categories.size) {
            throw firstFailure!!
        }
    }.flowOn(mergeDispatcher)

    /**
     * Every search source is asked at once and their answers merged: Ola (with a key), Photon
     * and the phone's geocoder. Each misses places the others find, and any of them can be down,
     * so the list shows as soon as one answers and grows as the others do. A venue found twice
     * keeps the copy of the earlier source in that order. When every source fails, the first
     * source's failure is thrown.
     *
     * [near] biases each provider's search; [rankFrom] is the point the merged list is sorted
     * from. Without one (nothing chosen or located yet) the list keeps the providers' order.
     */
    fun suggestions(query: String, near: GeoPoint?, rankFrom: GeoPoint? = near): Flow<List<Suggestion>> {
        val sources = listOfNotNull(primary, fallback?.takeIf { usingOla }, phoneSearch)
        if (sources.size == 1) return flow { emit(withFallback { it.suggest(query, near) }) }
        return channelFlow {
            val calls = sources.map { source -> async { attempt { source.suggest(query, near) } } }
            val answered = arrayOfNulls<Result<List<Suggestion>>>(calls.size)
            repeat(calls.size) {
                val (index, result) = select<Pair<Int, Result<List<Suggestion>>>> {
                    calls.forEachIndexed { i, call ->
                        if (answered[i] == null) call.onAwait { i to it }
                    }
                }
                answered[index] = result
                if (result.isSuccess) {
                    send(mergeSuggestions(answered.flatMap { it?.getOrNull().orEmpty() }, rankFrom))
                }
            }
            if (answered.none { it!!.isSuccess }) throw answered[0]!!.exceptionOrNull()!!
        }
    }

    /** The full list [suggestions] ends with. */
    suspend fun suggest(query: String, near: GeoPoint?, rankFrom: GeoPoint? = near): List<Suggestion> =
        suggestions(query, near, rankFrom).last()

    suspend fun resolve(s: Suggestion): Place? {
        val phone = phoneSearch
        if (phone != null && s.id.startsWith(GeocoderPlacesProvider.PREFIX)) return phone.resolve(s)
        return withFallback { it.resolve(s) }
    }

    /** The place under a pin; the phone's geocoder names it when the map providers cannot. */
    suspend fun placeAt(point: GeoPoint): Place? {
        val phone = phoneSearch ?: return withFallback { it.placeAt(point) }
        val found = try {
            withFallback { it.placeAt(point) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            if (e.kind == PlacesException.Kind.OFFLINE) throw e
            return phone.placeAt(point)
        }
        return found ?: attempt { phone.placeAt(point) }.getOrNull()
    }

    private suspend fun <T> withFallback(gate: Semaphore? = null, call: suspend (PlacesProvider) -> T): T {
        try {
            return call(primary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            val backup = fallback
            if (backup == null || e.kind == PlacesException.Kind.OFFLINE) throw e
            return if (gate != null) gate.withPermit { call(backup) } else call(backup)
        }
    }

    private suspend fun <T> attempt(call: suspend () -> T): Result<T> =
        try {
            Result.success(call())
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            Result.failure(e)
        }

    /**
     * Drops later copies of a venue (so Ola's record wins over Photon's) unless only the later
     * copy has coordinates, then sorts by distance from [rankFrom]; suggestions without coordinates
     * follow in provider order. With no [rankFrom], all of them keep provider order.
     */
    private fun mergeSuggestions(all: List<Suggestion>, rankFrom: GeoPoint?): List<Suggestion> {
        val unique = ArrayList<Suggestion>(all.size)
        for (s in all) {
            val copy = unique.indexOfFirst { PlaceText.sameVenue(it, s) }
            when {
                copy < 0 -> unique += s
                !unique[copy].isLocated() && s.isLocated() -> unique[copy] = s
            }
        }
        val distances = unique.map { s ->
            val lat = s.latitude
            val lng = s.longitude
            if (rankFrom == null || lat == null || lng == null) null else metersBetween(rankFrom.latitude, rankFrom.longitude, lat, lng)
        }
        val located = unique.indices.filter { distances[it] != null }.sortedBy { distances[it] }
        val unlocated = unique.indices.filter { distances[it] == null }
        return (located + unlocated).take(MAX_SUGGESTIONS).map { unique[it] }
    }

    private fun Suggestion.isLocated() = latitude != null && longitude != null

    private class Entry(val place: Place, val normalizedName: String, val nameTokens: Set<String>)

    /** Sorted, capped, deduped buffer; names are normalised once per place. */
    private inner class MergeBuffer {
        private val entries = ArrayList<Entry>()
        private val byId = HashMap<String, Entry>()

        fun add(incoming: List<Place>, center: GeoPoint) {
            for (raw in incoming) {
                if (isHidden(raw)) continue
                val distance = metersBetween(center.latitude, center.longitude, raw.latitude, raw.longitude)
                val entry = Entry(
                    raw.copy(distanceMeters = distance.toInt()),
                    DeletedPlacesStore.normalize(raw.name),
                    PlaceText.nameTokens(raw.name)
                )
                val duplicate = byId[entry.place.id] ?: entries.firstOrNull { sameVenue(it, entry) }
                if (duplicate == null) {
                    entries += entry
                    byId[entry.place.id] = entry
                } else if (entry.place.distanceMeters < duplicate.place.distanceMeters) {
                    entries.remove(duplicate)
                    byId.remove(duplicate.place.id)
                    entries += entry
                    byId[entry.place.id] = entry
                }
            }
            entries.sortBy { it.place.distanceMeters }
            while (entries.size > MAX_RESULTS) byId.remove(entries.removeAt(entries.lastIndex).place.id)
        }

        fun snapshot(): List<Place> = entries.map { it.place }

        /** The same name close by, or a variant of the name ("Pvt Ltd", "&" for "And") at the same spot. */
        private fun sameVenue(a: Entry, b: Entry): Boolean {
            if (a.normalizedName == b.normalizedName &&
                metersBetween(a.place.latitude, a.place.longitude, b.place.latitude, b.place.longitude) < DEDUPE_METERS
            ) {
                return true
            }
            return PlaceText.sameVenue(a.place, a.nameTokens, b.place, b.nameTokens) ||
                PlaceText.looselySameVenue(a.place, b.place)
        }
    }

    private fun metersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, out)
        return out[0]
    }

    companion object {
        private const val MAX_RESULTS = 60
        private const val MAX_SUGGESTIONS = 8
        // A campus is often mapped twice, as a point and as its outline, up to ~110 m apart.
        private const val DEDUPE_METERS = 150f
        private val USER_AGENT = "Hush/${BuildConfig.VERSION_NAME} (Android; +${BuildConfig.CONTACT_URL})"

        fun create(context: Context): PlacesRepository {
            val appContext = context.applicationContext
            val (primary, fallback) = providersFor(
                olaKey = BuildConfig.OLA_MAPS_API_KEY,
                olaHttp = UrlConnectionHttpClient(connectTimeoutMs = 5_000, readTimeoutMs = 10_000, userAgent = USER_AGENT),
                // Overpass may take most of its 55 s query timeout before answering.
                overpassHttp = UrlConnectionHttpClient(connectTimeoutMs = 10_000, readTimeoutMs = 60_000, userAgent = USER_AGENT),
                // Short like Ola's: without a key every suggestion and pin lookup waits on Photon alone,
                // and a Nearby search moves on to Overpass only once Photon gives up.
                photonHttp = UrlConnectionHttpClient(connectTimeoutMs = 5_000, readTimeoutMs = 10_000, userAgent = USER_AGENT)
            )
            return PlacesRepository(
                primary = primary,
                fallback = fallback,
                isHidden = { DeletedPlacesStore.isPlaceDeleted(appContext, it.name, it.latitude, it.longitude) },
                phoneSearch = GeocoderPlacesProvider.create(appContext)
            )
        }

        /** Ola first with OpenStreetMap as fallback when a key is set; otherwise OpenStreetMap alone. */
        internal fun providersFor(
            olaKey: String,
            olaHttp: HttpClient,
            overpassHttp: HttpClient,
            photonHttp: HttpClient
        ): Pair<PlacesProvider, PlacesProvider?> {
            val osm = OsmPlacesProvider(overpassHttp, photonHttp = photonHttp)
            return if (olaKey.isNotBlank()) OlaPlacesProvider(olaHttp, olaKey.trim()) to osm else osm to null
        }
    }
}
