package com.silentzone.data.places

import android.os.SystemClock
import java.math.BigDecimal
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Free fallback provider: Photon for nearby places, suggestions and reverse lookup, with Overpass
 * as the backup for nearby places.
 *
 * Photon answers one category in about a second. When it is down or rate-limited, [nearby] asks
 * Overpass, whose public servers take 35–40 s around Bangalore, so that path does not query per
 * category: the first call for an area fetches every Hush category in one query, and the calls
 * for the other categories share that request (or its result, for [CACHE_MILLIS], without asking
 * Photon again). Failures are not kept: the next call asks again.
 *
 * Overpass and Photon get separate clients: Overpass needs a long read timeout, which a slow
 * Photon must not get. Without an Ola key, suggestions and pin lookups wait on Photon alone, and
 * [nearby] only asks Overpass once Photon has given up; under Ola, the merged suggestion list
 * waits for Photon too.
 */
class OsmPlacesProvider(
    private val overpassHttp: HttpClient,
    private val overpassMirrors: List<String> = listOf(
        // mail.ru first: overpass-api.de is often at capacity and can hang a query for a minute.
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter"
    ),
    private val photonBase: String = "https://photon.komoot.io",
    /**
     * Milliseconds on a clock that only moves forward and keeps counting through deep sleep
     * (System.nanoTime stops then); injectable for tests.
     */
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    /** Every Photon call (nearby, suggestions, reverse lookup) goes through this client. */
    private val photonHttp: HttpClient
) : PlacesProvider {

    override val id: String = "osm"

    /** Suggestion id -> humanised Photon osm_value, from the latest suggest() call. */
    @Volatile
    private var suggestionTypes: Map<String, String> = emptyMap()

    /** An Overpass area: the centre in units of 0.0001° (about 11 m) and the radius. */
    private data class Area(val latE4: Long, val lngE4: Long, val radiusMeters: Int)

    private class Fetched(val places: List<Place>, val atMillis: Long)

    /** Until when (on [now]) Photon is skipped after failing: a hung Photon costs each call its timeout. */
    @Volatile
    private var photonDownUntil = 0L

    /** The Overpass mirror that answered last; the next query starts there. */
    @Volatile
    private var goodMirror = 0

    private val areaLock = Mutex()
    private val fetched = HashMap<Area, Fetched>()
    private val inFlight = HashMap<Area, CompletableDeferred<List<Place>>>()

    override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
        val tags = PlaceCategories.photonTags(category)
        if (tags.isEmpty()) return emptyList()
        val area = Area(Math.round(center.latitude * 1e4), Math.round(center.longitude * 1e4), radiusMeters)
        // Photon failed here moments ago and Overpass answered: use that rather than wait on Photon again.
        areaLock.withLock { freshPlaces(area) }?.let { cached -> return cached.filter { it.category == category } }
        return try {
            photonNearby(center, radiusMeters, category, tags)
        } catch (e: PlacesException) {
            // Offline, Overpass would fail too. Otherwise (down, rate-limited) the shared query answers.
            if (e.kind == PlacesException.Kind.OFFLINE) throw e
            placesIn(area).filter { it.category == category }
        }
    }

    /** Photon's places of [category] within [radiusMeters] of [center], in Photon's order (nearest first). */
    private suspend fun photonNearby(
        center: GeoPoint,
        radiusMeters: Int,
        category: String,
        tags: List<String>
    ): List<Place> {
        val radiusKm = BigDecimal.valueOf(radiusMeters.toLong(), 3).stripTrailingZeros().toPlainString()
        val filters = tags.joinToString("") { "&osm_tag=${enc(it)}" }
        val features = photonFeatures(
            "$photonBase/reverse?lat=${center.latitude}&lon=${center.longitude}" +
                "&radius=$radiusKm&limit=$PHOTON_NEARBY_LIMIT$filters"
        )
        val places = ArrayList<Place>()
        for (f in namedFeatures(features)) {
            if (PlaceText.metersBetween(center.latitude, center.longitude, f.latitude, f.longitude) > radiusMeters) continue
            val match = PlaceCategories.fromOsmTags(mapOf(f.props.optString("osm_key") to f.props.optString("osm_value")))
                ?.takeIf { it.category == category } ?: continue
            places += Place(
                id = photonId(f.props),
                name = f.name,
                category = category,
                typeLabel = match.typeLabel,
                area = photonArea(f.props),
                latitude = f.latitude,
                longitude = f.longitude
            )
        }
        return places
    }

    /** The cached Overpass answer for [area] while it is fresh. Call with [areaLock] held. */
    private fun freshPlaces(area: Area): List<Place>? =
        fetched[area]?.takeIf { now() - it.atMillis in 0 until CACHE_MILLIS }?.places

    /** Every Hush place in [area]: cached, shared with a request already running, or fetched now. */
    private suspend fun placesIn(area: Area): List<Place> {
        while (true) {
            var owned: CompletableDeferred<List<Place>>? = null
            val pending = areaLock.withLock {
                freshPlaces(area)?.let { return it }
                inFlight[area] ?: CompletableDeferred<List<Place>>().also {
                    inFlight[area] = it
                    owned = it
                }
            }
            val request = owned
            if (request == null) {
                try {
                    return pending.await()
                } catch (e: CancellationException) {
                    // The caller that ran the request was cancelled. Unless this one was too, ask again.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            val outcome = try {
                Result.success(parsePlaces(fetchElements(buildQuery(area))))
            } catch (e: Throwable) {
                Result.failure(e)
            }
            // Always runs, even for a cancelled caller, so that no one waits on the request forever.
            withContext(NonCancellable) {
                areaLock.withLock {
                    inFlight.remove(area)
                    outcome.onSuccess { places ->
                        val at = now()
                        fetched.values.removeAll { at - it.atMillis !in 0 until CACHE_MILLIS }
                        fetched[area] = Fetched(places, at)
                    }
                }
                outcome.fold({ request.complete(it) }, { request.completeExceptionally(it) })
            }
            return outcome.getOrThrow()
        }
    }

    override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val bias = near?.let { "&lat=${it.latitude}&lon=${it.longitude}" }.orEmpty()
        val url = "$photonBase/api?q=${enc(q)}$bias&limit=8"
        val out = ArrayList<Suggestion>()
        val types = HashMap<String, String>()
        for (f in namedFeatures(photonFeatures(url))) {
            val sid = photonId(f.props)
            types[sid] = humanise(f.props.optString("osm_value"))
            out += Suggestion(
                id = sid,
                primary = f.name,
                secondary = photonSecondary(f.props),
                latitude = f.latitude,
                longitude = f.longitude
            )
        }
        suggestionTypes = types
        return out
    }

    override suspend fun resolve(suggestion: Suggestion): Place? {
        val lat = suggestion.latitude ?: return null
        val lon = suggestion.longitude ?: return null
        return Place(
            id = suggestion.id,
            name = suggestion.primary,
            category = null,
            typeLabel = suggestionTypes[suggestion.id] ?: "Place",
            area = PlaceText.cleanArea(suggestion.secondary),
            latitude = lat,
            longitude = lon
        )
    }

    override suspend fun placeAt(point: GeoPoint): Place? {
        val features = photonFeatures("$photonBase/reverse?lat=${point.latitude}&lon=${point.longitude}")
        val f = namedFeatures(features).firstOrNull() ?: return null
        return Place(
            id = photonId(f.props),
            name = f.name,
            category = null,
            typeLabel = humanise(f.props.optString("osm_value")),
            area = photonArea(f.props),
            latitude = f.latitude,
            longitude = f.longitude
        )
    }

    /** One query for every Hush category in [area]. */
    private fun buildQuery(area: Area): String {
        val around = "(around:${area.radiusMeters},${degrees(area.latE4)},${degrees(area.lngE4)})"
        val body = ALL_SELECTORS.joinToString("") { sel ->
            "node$sel$around;way$sel$around;relation$sel$around;"
        }
        return "[out:json][timeout:$QUERY_TIMEOUT_SECONDS];($body);out center tags;"
    }

    private fun degrees(e4: Long): String = BigDecimal.valueOf(e4, 4).stripTrailingZeros().toPlainString()

    private fun parsePlaces(elements: JSONArray): List<Place> {
        val places = ArrayList<Place>(elements.length())
        for (i in 0 until elements.length()) {
            toPlace(elements.optJSONObject(i) ?: continue)?.let { places += it }
        }
        return places
    }

    private suspend fun fetchElements(query: String): JSONArray {
        var sawQuota = false
        val start = goodMirror.coerceIn(0, (overpassMirrors.size - 1).coerceAtLeast(0))
        for (step in overpassMirrors.indices) {
            val index = (start + step) % overpassMirrors.size
            try {
                val resp = overpassHttp.postForm(overpassMirrors[index], mapOf("data" to query))
                if (resp.code == 429) sawQuota = true
                if (resp.code !in 200..299) continue
                val json = JSONObject(resp.body)
                val elements = json.optJSONArray("elements") ?: JSONArray()
                if (elements.length() == 0 && json.has("remark")) continue
                goodMirror = index
                return elements
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlacesException) {
                if (e.kind == PlacesException.Kind.OFFLINE) throw e
            } catch (e: Exception) {
                // malformed body: try next mirror
            }
        }
        throw PlacesException(
            if (sawQuota) PlacesException.Kind.QUOTA else PlacesException.Kind.UNAVAILABLE,
            "All Overpass mirrors failed"
        )
    }

    private suspend fun photonFeatures(url: String): JSONArray {
        if (photonDownUntil > 0 && now() < photonDownUntil) throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Photon failed moments ago")
        try {
            return photonAnswer(url)
        } catch (e: PlacesException) {
            if (e.kind != PlacesException.Kind.OFFLINE) photonDownUntil = now() + PHOTON_BACKOFF_MILLIS
            throw e
        }
    }

    private suspend fun photonAnswer(url: String): JSONArray {
        val resp = try {
            photonHttp.get(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            throw e
        } catch (e: Exception) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Photon request failed", e)
        }
        if (resp.code !in 200..299) {
            val kind = if (resp.code == 429) PlacesException.Kind.QUOTA else PlacesException.Kind.UNAVAILABLE
            throw PlacesException(kind, "Photon HTTP ${resp.code}")
        }
        val json = try {
            JSONObject(resp.body)
        } catch (e: Exception) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Photon returned invalid JSON", e)
        }
        // An answer without a features array is malformed, not empty.
        return json.optJSONArray("features")
            ?: throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Photon returned no features")
    }

    /** A Photon feature with a name and usable coordinates. */
    private class PhotonFeature(val props: JSONObject, val name: String, val latitude: Double, val longitude: Double)

    /** The [features] that have a name and usable coordinates, in Photon's order. */
    private fun namedFeatures(features: JSONArray): List<PhotonFeature> {
        val out = ArrayList<PhotonFeature>(features.length())
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val props = f.optJSONObject("properties") ?: continue
            val name = props.optString("name").trim()
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            // [lon, lat]; NaN where a value is missing or not a number.
            val lat = coords.optDouble(1)
            val lon = coords.optDouble(0)
            if (name.isEmpty() || lat.isNaN() || lon.isNaN()) continue
            out += PhotonFeature(props, name, lat, lon)
        }
        return out
    }

    private fun toPlace(el: JSONObject): Place? {
        val tagsJson = el.optJSONObject("tags") ?: return null
        val tags = HashMap<String, String>()
        tagsJson.keys().forEach { k -> tags[k] = tagsJson.optString(k) }
        val name = tags["name"]?.trim().orEmpty()
        if (name.isEmpty()) return null
        val match = PlaceCategories.fromOsmTags(tags) ?: return null
        val center = el.optJSONObject("center")
        val lat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: return null
        val lon = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: return null
        if (lat.isNaN() || lon.isNaN()) return null
        val area = listOf("addr:suburb", "addr:city")
            .firstNotNullOfOrNull { tags[it]?.trim()?.takeIf { v -> v.isNotEmpty() } }
        return Place(
            id = "osm:${el.optString("type")}/${el.optLong("id")}",
            name = name,
            category = match.category,
            typeLabel = match.typeLabel,
            area = PlaceText.cleanArea(area),
            latitude = lat,
            longitude = lon
        )
    }

    private fun photonId(props: JSONObject): String =
        "osm:${props.optString("osm_type").lowercase()}/${props.optLong("osm_id")}"

    /** The area line for a suggestion (Photon's search). */
    private fun photonSecondary(props: JSONObject): String? {
        val parts = listOf("district", "city")
            .map { props.optString(it).trim() }
            .filter { it.isNotEmpty() }
        val chosen = parts.ifEmpty { listOf(props.optString("state").trim()).filter { it.isNotEmpty() } }
        return PlaceText.cleanArea(chosen.joinToString(", "))
    }

    /**
     * The area line for a Photon /reverse result: the neighbourhood, then the city. /reverse names
     * the neighbourhood in `locality` (`district` is rare), and its `city` often starts with one
     * ("Indira Nagar, Bangalore"), so only the city's last part follows the neighbourhood.
     */
    private fun photonArea(props: JSONObject): String? {
        val local = listOf("locality", "district").map { props.optString(it).trim() }.firstOrNull { it.isNotEmpty() }
        val city = props.optString("city").trim()
        return when {
            local != null -> PlaceText.cleanArea("$local, ${city.substringAfterLast(',').trim()}")
            city.isNotEmpty() -> PlaceText.cleanArea(city)
            else -> props.optString("state").trim().ifEmpty { null }
        }
    }

    private fun humanise(value: String): String {
        val v = value.trim().replace('_', ' ')
        return if (v.isEmpty()) "Place" else v.replaceFirstChar { it.uppercase() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private companion object {
        const val CACHE_MILLIS = 2 * 60 * 1000L
        const val PHOTON_BACKOFF_MILLIS = 60 * 1000L
        // Under the 60 s read timeout PlacesRepository gives the OSM client.
        const val QUERY_TIMEOUT_SECONDS = 55
        // Photon's maximum.
        const val PHOTON_NEARBY_LIMIT = 50
        val ALL_SELECTORS: List<String> =
            SmartCategoryManager.ALL_CATEGORIES.flatMap { PlaceCategories.osmSelectors(it) }.distinct()
    }
}
