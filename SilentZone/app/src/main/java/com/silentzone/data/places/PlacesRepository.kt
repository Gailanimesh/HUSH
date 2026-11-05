package com.silentzone.data.places

import android.content.Context
import android.location.Location
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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
    private val isHidden: (Place) -> Boolean = { false }
) {
    val usingOla: Boolean get() = primary.id == "ola"

    fun nearby(center: GeoPoint, radiusMeters: Int, categories: Set<String>): Flow<List<Place>> = channelFlow {
        val semaphore = Semaphore(if (usingOla) 3 else 2)
        val mutex = Mutex()
        val merged = ArrayList<Place>()
        var failures = 0
        var firstFailure: PlacesException? = null

        coroutineScope {
            for (category in categories) {
                launch {
                    val found = try {
                        semaphore.withPermit {
                            withFallback { it.nearby(center, radiusMeters, category) }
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
                    val snapshot = mutex.withLock {
                        mergeInto(merged, found, center)
                        merged.take(MAX_RESULTS)
                    }
                    send(snapshot)
                }
            }
        }
        if (categories.isNotEmpty() && failures == categories.size) {
            throw firstFailure!!
        }
    }

    suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> =
        withFallback { it.suggest(query, near) }

    suspend fun resolve(s: Suggestion): Place? = withFallback { it.resolve(s) }

    suspend fun placeAt(point: GeoPoint): Place? = withFallback { it.placeAt(point) }

    private suspend fun <T> withFallback(call: suspend (PlacesProvider) -> T): T {
        try {
            return call(primary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            val backup = fallback
            if (backup == null || e.kind == PlacesException.Kind.OFFLINE) throw e
            return call(backup)
        }
    }

    /** Adds [incoming] to [merged] (kept sorted by distance), skipping hidden and duplicate places. */
    private fun mergeInto(merged: MutableList<Place>, incoming: List<Place>, center: GeoPoint) {
        for (raw in incoming) {
            if (isHidden(raw)) continue
            val place = raw.copy(distanceMeters = distanceFrom(center, raw).toInt())
            val normalized = DeletedPlacesStore.normalize(place.name)
            val duplicate = merged.any { existing ->
                existing.id == place.id ||
                    (DeletedPlacesStore.normalize(existing.name) == normalized &&
                        metersBetween(existing.latitude, existing.longitude, place.latitude, place.longitude) < DEDUPE_METERS)
            }
            if (!duplicate) merged += place
        }
        merged.sortBy { it.distanceMeters }
    }

    private fun distanceFrom(center: GeoPoint, place: Place): Float =
        metersBetween(center.latitude, center.longitude, place.latitude, place.longitude)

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
            return PlacesRepository(
                primary = OsmPlacesProvider(
                    UrlConnectionHttpClient(connectTimeoutMs = 10_000, readTimeoutMs = 30_000, userAgent = USER_AGENT)
                ),
                fallback = null,
                isHidden = { DeletedPlacesStore.isPlaceDeleted(appContext, it.name, it.latitude, it.longitude) }
            )
        }
    }
}
