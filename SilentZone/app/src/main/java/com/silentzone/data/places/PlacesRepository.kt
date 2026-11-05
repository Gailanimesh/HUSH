package com.silentzone.data.places

import android.content.Context
import android.location.Location
import com.silentzone.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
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
    private val mergeDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    val usingOla: Boolean get() = primary.id == "ola"

    fun nearby(center: GeoPoint, radiusMeters: Int, categories: Set<String>): Flow<List<Place>> = channelFlow {
        val semaphore = Semaphore(if (usingOla) 3 else 2)
        // Overpass allows two concurrent queries per client, so the fallback gets its own bound.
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

    suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> =
        withFallback { it.suggest(query, near) }

    suspend fun resolve(s: Suggestion): Place? = withFallback { it.resolve(s) }

    suspend fun placeAt(point: GeoPoint): Place? = withFallback { it.placeAt(point) }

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

    private class Entry(val place: Place, val normalizedName: String)

    /** Sorted, capped, deduped buffer; names are normalised once per place. */
    private inner class MergeBuffer {
        private val entries = ArrayList<Entry>()
        private val byId = HashMap<String, Entry>()

        fun add(incoming: List<Place>, center: GeoPoint) {
            for (raw in incoming) {
                if (isHidden(raw)) continue
                val distance = metersBetween(center.latitude, center.longitude, raw.latitude, raw.longitude)
                val entry = Entry(raw.copy(distanceMeters = distance.toInt()), DeletedPlacesStore.normalize(raw.name))
                val duplicate = byId[entry.place.id] ?: entries.firstOrNull {
                    it.normalizedName == entry.normalizedName &&
                        metersBetween(it.place.latitude, it.place.longitude, entry.place.latitude, entry.place.longitude) < DEDUPE_METERS
                }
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
    }

    private fun metersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, out)
        return out[0]
    }

    companion object {
        private const val MAX_RESULTS = 60
        private const val DEDUPE_METERS = 40f
        private const val USER_AGENT = "Hush/1.1 (Android; +https://github.com/Gailanimesh/personal-projects)"

        fun create(context: Context): PlacesRepository {
            val appContext = context.applicationContext
            val (primary, fallback) = providersFor(
                olaKey = BuildConfig.OLA_MAPS_API_KEY,
                olaHttp = UrlConnectionHttpClient(connectTimeoutMs = 5_000, readTimeoutMs = 10_000, userAgent = USER_AGENT),
                osmHttp = UrlConnectionHttpClient(connectTimeoutMs = 10_000, readTimeoutMs = 30_000, userAgent = USER_AGENT)
            )
            return PlacesRepository(
                primary = primary,
                fallback = fallback,
                isHidden = { DeletedPlacesStore.isPlaceDeleted(appContext, it.name, it.latitude, it.longitude) }
            )
        }

        /** Ola first with OpenStreetMap as fallback when a key is set; otherwise OpenStreetMap alone. */
        internal fun providersFor(
            olaKey: String,
            olaHttp: HttpClient,
            osmHttp: HttpClient
        ): Pair<PlacesProvider, PlacesProvider?> {
            val osm = OsmPlacesProvider(osmHttp)
            return if (olaKey.isNotBlank()) OlaPlacesProvider(olaHttp, olaKey.trim()) to osm else osm to null
        }
    }
}
