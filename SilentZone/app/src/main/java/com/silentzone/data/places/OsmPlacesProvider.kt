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
 * for the other categories share that request (or its result, for [CACHE_MILLIS]). Failures are
 * not kept: the next call asks again.
 *
 * Overpass and Photon get separate clients: Overpass needs a long read timeout, which a slow
 * Photon must not get, since under Ola every suggestion waits for Photon as well.
 */
class OsmPlacesProvider(
    private val overpassHttp: HttpClient,
    private val overpassMirrors: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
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

    private val areaLock = Mutex()
    private val fetched = HashMap<Area, Fetched>()
    private val inFlight = HashMap<Area, CompletableDeferred<List<Place>>>()

    override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
        val tags = PlaceCategories.photonTags(category)
        if (tags.isEmpty()) return emptyList()
        return try {
            photonNearby(center, radiusMeters, category, tags)
        } catch (e: PlacesException) {
            // Offline, Overpass would fail too. Otherwise (down, rate-limited) the shared query answers.
            if (e.kind == PlacesException.Kind.OFFLINE) throw e
            val area = Area(Math.round(center.latitude * 1e4), Math.round(center.longitude * 1e4), radiusMeters)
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
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val props = f.optJSONObject("properties") ?: continue
            val name = props.optString("name").trim()
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates")
            if (name.isEmpty() || coords == null || coords.length() < 2) continue
            val lat = coords.optDouble(1)
            val lon = coords.optDouble(0)
            if (lat.isNaN() || lon.isNaN()) continue
            if (PlaceText.metersBetween(center.latitude, center.longitude, lat, lon) > radiusMeters) continue
            val match = PlaceCategories.fromOsmTags(mapOf(props.optString("osm_key") to props.optString("osm_value")))
                ?.takeIf { it.category == category } ?: continue
            places += Place(
                id = photonId(props),
                name = name,
                category = category,
                typeLabel = match.typeLabel,
                area = photonSecondary(props),
                latitude = lat,
                longitude = lon
            )
        }
        return places
    }

    /** Every Hush place in [area]: cached, shared with a request already running, or fetched now. */
    private suspend fun placesIn(area: Area): List<Place> {
        while (true) {
            var owned: CompletableDeferred<List<Place>>? = null
            val pending = areaLock.withLock {
                val cached = fetched[area]
                if (cached != null && now() - cached.atMillis in 0 until CACHE_MILLIS) return cached.places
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
        val features = photonFeatures(url)
        val out = ArrayList<Suggestion>()
        val types = HashMap<String, String>()
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val props = f.optJSONObject("properties") ?: continue
            val name = props.optString("name").trim()
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates")
            if (name.isEmpty() || coords == null || coords.length() < 2) continue
            val sid = photonId(props)
            types[sid] = humanise(props.optString("osm_value"))
            out += Suggestion(
                id = sid,
                primary = name,
                secondary = photonSecondary(props),
                latitude = coords.getDouble(1),
                longitude = coords.getDouble(0)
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
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val props = f.optJSONObject("properties") ?: continue
            val name = props.optString("name").trim()
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates")
            if (name.isEmpty() || coords == null || coords.length() < 2) continue
            return Place(
                id = photonId(props),
                name = name,
                category = null,
                typeLabel = humanise(props.optString("osm_value")),
                area = photonSecondary(props),
                latitude = coords.getDouble(1),
                longitude = coords.getDouble(0)
            )
        }
        return null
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
        for (mirror in overpassMirrors) {
            try {
                val resp = overpassHttp.postForm(mirror, mapOf("data" to query))
                if (resp.code == 429) sawQuota = true
                if (resp.code !in 200..299) continue
                val json = JSONObject(resp.body)
                val elements = json.optJSONArray("elements") ?: JSONArray()
                if (elements.length() == 0 && json.has("remark")) continue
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
        return try {
            JSONObject(resp.body).optJSONArray("features") ?: JSONArray()
        } catch (e: Exception) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Photon returned invalid JSON", e)
        }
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

    private fun photonSecondary(props: JSONObject): String? {
        val parts = listOf("district", "city")
            .map { props.optString(it).trim() }
            .filter { it.isNotEmpty() }
        val chosen = parts.ifEmpty { listOf(props.optString("state").trim()).filter { it.isNotEmpty() } }
        return PlaceText.cleanArea(chosen.joinToString(", "))
    }

    private fun humanise(value: String): String {
        val v = value.trim().replace('_', ' ')
        return if (v.isEmpty()) "Place" else v.replaceFirstChar { it.uppercase() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private companion object {
        const val CACHE_MILLIS = 2 * 60 * 1000L
        // Under the 60 s read timeout PlacesRepository gives the OSM client.
        const val QUERY_TIMEOUT_SECONDS = 55
        // Photon's maximum.
        const val PHOTON_NEARBY_LIMIT = 50
        val ALL_SELECTORS: List<String> =
            SmartCategoryManager.ALL_CATEGORIES.flatMap { PlaceCategories.osmSelectors(it) }.distinct()
    }
}
