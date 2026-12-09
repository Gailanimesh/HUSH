package com.silentzone.data.places

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Search and pin names from the phone's own geocoder (Google's location service on most phones):
 * free, keyless, and independent of the public OpenStreetMap servers, so search keeps working
 * when they are down. It knows addresses and landmarks, not categories, so it has no [nearby].
 */
class GeocoderPlacesProvider(private val lookup: GeoLookup) : PlacesProvider {

    override val id: String = "phone"

    /** One geocoder answer, reduced to the fields Hush uses. */
    data class Found(
        val featureName: String?,
        val thoroughfare: String?,
        val subLocality: String?,
        val locality: String?,
        val adminArea: String?,
        val addressLine: String?,
        val latitude: Double,
        val longitude: Double
    )

    /** The geocoder itself, behind an interface so the mapping can be tested off-device. */
    interface GeoLookup {
        suspend fun byName(query: String, near: GeoPoint?, max: Int): List<Found>
        suspend fun byPoint(point: GeoPoint): List<Found>
    }

    override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> = emptyList()

    override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return lookup.byName(q, near, MAX_RESULTS).mapNotNull { f ->
            val name = nameOf(f)?.let { named(it, q) } ?: return@mapNotNull null
            Suggestion(
                id = idFor(f, name),
                primary = name,
                secondary = areaOf(f, name),
                latitude = f.latitude,
                longitude = f.longitude
            )
        }.distinctBy { it.id }
    }

    override suspend fun resolve(suggestion: Suggestion): Place? {
        val lat = suggestion.latitude ?: return null
        val lon = suggestion.longitude ?: return null
        return Place(
            id = suggestion.id,
            name = suggestion.primary,
            category = null,
            // The geocoder doesn't say what kind of place it is.
            typeLabel = "",
            area = PlaceText.cleanArea(suggestion.secondary),
            latitude = lat,
            longitude = lon
        )
    }

    override suspend fun placeAt(point: GeoPoint): Place? {
        val f = lookup.byPoint(point).firstOrNull() ?: return null
        val name = nameOf(f) ?: return null
        return Place(
            id = idFor(f, name),
            name = name,
            category = null,
            // The geocoder doesn't say what kind of place it is.
            typeLabel = "",
            area = areaOf(f, name),
            latitude = point.latitude,
            longitude = point.longitude
        )
    }

    companion object {
        const val PREFIX = "phone:"
        private const val MAX_RESULTS = 6

        /** A Plus Code such as "H2VQ+6J6" (or "H2VQ+6J6 Guruvayur"), which names no place. */
        private val PLUS_CODE = Regex("^[23456789CFGHJMPQRVWX]{2,8}\\+[23456789CFGHJMPQRVWX]*(\\s.*)?$", RegexOption.IGNORE_CASE)

        fun create(context: Context): GeocoderPlacesProvider? =
            if (Geocoder.isPresent()) GeocoderPlacesProvider(AndroidGeoLookup(context.applicationContext)) else null

        /**
         * The place's own name: the feature name unless it is only a house number or postcode
         * ("12", "560001"), then the street, then the neighbourhood or town.
         */
        internal fun nameOf(f: Found): String? {
            val feature = f.featureName?.trim().orEmpty()
            if (feature.isNotEmpty() && feature.any { it.isLetter() } && !PLUS_CODE.matches(feature)) return feature
            return listOf(f.thoroughfare, f.subLocality, f.locality)
                .firstNotNullOfOrNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                ?: f.addressLine?.substringBefore(',')?.trim()?.takeIf { it.any { c -> c.isLetter() } }
        }

        /**
         * The geocoder often names a match only by its kind ("Temple" for "Guruvayur Temple"). When
         * every word of [found] is in the [query] and the query says more, the query is the name.
         */
        internal fun named(found: String, query: String): String {
            val words = { s: String -> s.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() } }
            val foundWords = words(found)
            val queryWords = words(query)
            if (foundWords.isEmpty() || queryWords.size <= foundWords.size || !queryWords.containsAll(foundWords)) return found
            return query.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        }

        /** The neighbourhood and town, leaving out whichever one is already the name. */
        internal fun areaOf(f: Found, name: String): String? {
            val parts = listOf(f.subLocality, f.locality)
                .mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() && !v.equals(name, ignoreCase = true) } }
                .distinct()
                .ifEmpty { listOfNotNull(f.adminArea?.trim()?.takeIf { it.isNotEmpty() && !it.equals(name, true) }) }
            return PlaceText.cleanArea(parts.joinToString(", ").ifEmpty { null })
        }

        private fun idFor(f: Found, name: String): String =
            PREFIX + String.format(Locale.ROOT, "%.5f,%.5f", f.latitude, f.longitude) + ":" + name.lowercase(Locale.ROOT)
    }
}

/** [GeocoderPlacesProvider.GeoLookup] on Android's [Geocoder]. */
private class AndroidGeoLookup(private val context: Context) : GeocoderPlacesProvider.GeoLookup {

    override suspend fun byName(query: String, near: GeoPoint?, max: Int): List<GeocoderPlacesProvider.Found> {
        // Prefer answers around the map's view, then anywhere when there are none there.
        if (near != null) {
            val box = call { g, done ->
                fromName(g, query, max, near.latitude - BOX, near.longitude - BOX, near.latitude + BOX, near.longitude + BOX, done)
            }
            if (box.isNotEmpty()) return box.mapNotNull(::found)
        }
        return call { g, done -> fromName(g, query, max, null, null, null, null, done) }.mapNotNull(::found)
    }

    override suspend fun byPoint(point: GeoPoint): List<GeocoderPlacesProvider.Found> =
        call { g, done ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.getFromLocation(point.latitude, point.longitude, 1, listener(done))
            } else {
                @Suppress("DEPRECATION")
                done(Result.success(g.getFromLocation(point.latitude, point.longitude, 1).orEmpty()))
            }
        }.mapNotNull(::found)

    private fun fromName(
        g: Geocoder,
        query: String,
        max: Int,
        s: Double?, w: Double?, n: Double?, e: Double?,
        done: (Result<List<Address>>) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (s != null && w != null && n != null && e != null) {
                g.getFromLocationName(query, max, s, w, n, e, listener(done))
            } else {
                g.getFromLocationName(query, max, listener(done))
            }
        } else {
            @Suppress("DEPRECATION")
            val list = if (s != null && w != null && n != null && e != null) {
                g.getFromLocationName(query, max, s, w, n, e)
            } else {
                g.getFromLocationName(query, max)
            }
            done(Result.success(list.orEmpty()))
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun listener(done: (Result<List<Address>>) -> Unit): Geocoder.GeocodeListener =
        object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<Address>) = done(Result.success(addresses))
            override fun onError(errorMessage: String?) =
                done(Result.failure(IOException(errorMessage ?: "Geocoder failed")))
        }

    /** Runs one geocoder request off the main thread and maps its failures to [PlacesException]. */
    private suspend fun call(request: (Geocoder, (Result<List<Address>>) -> Unit) -> Unit): List<Address> =
        withContext(Dispatchers.IO) {
            try {
                suspendCancellableCoroutine { cont ->
                    try {
                        request(Geocoder(context, Locale.getDefault())) { result ->
                            if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
                        }
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            } catch (e: IOException) {
                throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Phone geocoder failed", e)
            } catch (e: IllegalArgumentException) {
                throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Phone geocoder rejected the request", e)
            }
        }

    private fun found(a: Address) = if (!a.hasLatitude() || !a.hasLongitude()) null else GeocoderPlacesProvider.Found(
        featureName = a.featureName,
        thoroughfare = a.thoroughfare,
        subLocality = a.subLocality,
        locality = a.locality,
        adminArea = a.adminArea,
        addressLine = if (a.maxAddressLineIndex >= 0) a.getAddressLine(0) else null,
        latitude = a.latitude,
        longitude = a.longitude
    )

    private companion object {
        /** Half the side of the search box around the map's view, in degrees (about 55 km). */
        const val BOX = 0.5
    }
}
