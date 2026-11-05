package com.silentzone.data.places

import java.math.BigDecimal
import java.net.URLEncoder
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ola Maps (Krutrim) Places v1, the primary provider when a key is configured.
 *
 * Formats confirmed against the live API on 2026-11-05:
 * - `nearbysearch` returns coordinates only with `withCentroid=true`, at most `limit` = 50
 *   predictions (5 by default), treats `types` as an OR list and answers HTTP 400 for any type
 *   it does not know. Its default ranking is used: `rankBy=distance` mostly surfaces records
 *   parked on placeholder points.
 * - `autocomplete` predictions carry `geometry.location`; `details` and `reverse-geocode` add
 *   `address_components`.
 * - Names and addresses sometimes carry HTML entities ("Brownie &amp; Cheese Cake").
 *
 * The key travels as the `api_key` query parameter and never appears in exception messages.
 */
class OlaPlacesProvider(
    private val http: HttpClient,
    private val apiKey: String,
    private val requestId: () -> String = { UUID.randomUUID().toString() }
) : PlacesProvider {

    override val id: String = "ola"

    /** Suggestion id -> Ola types, from the latest suggest() call. */
    @Volatile
    private var suggestionTypes: Map<String, List<String>> = emptyMap()

    override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
        val types = PlaceCategories.olaTypes(category)
        if (types.isEmpty()) return emptyList()
        val json = call(
            "nearbysearch",
            "layers=venue&types=${types.joinToString(",")}&location=${latLng(center)}" +
                "&radius=$radiusMeters&withCentroid=true&limit=$NEARBY_LIMIT"
        )
        val predictions = json.optJSONArray("predictions") ?: return emptyList()
        val places = ArrayList<Place>(predictions.length())
        for (i in 0 until predictions.length()) {
            val p = predictions.optJSONObject(i) ?: continue
            val placeId = p.text("place_id") ?: continue
            val name = p.optJSONObject("structured_formatting")?.label("main_text") ?: continue
            val location = locationOf(p) ?: continue
            val match = PlaceCategories.fromOlaTypes(stringsOf(p.optJSONArray("types")), within = category)
                ?: continue
            places += Place(
                id = PREFIX + placeId,
                name = name,
                category = match.category,
                typeLabel = match.typeLabel,
                area = areaFromAddress(p.optJSONObject("structured_formatting")?.label("secondary_text")),
                latitude = location.latitude,
                longitude = location.longitude
            )
        }
        return places
    }

    override suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion> {
        val q = query.trim()
        if (q.length < MIN_QUERY_LENGTH) return emptyList()
        val bias = near?.let { "&location=${latLng(it)}" }.orEmpty()
        val json = call("autocomplete", "input=${enc(q)}$bias")
        val predictions = json.optJSONArray("predictions") ?: JSONArray()
        val out = ArrayList<Suggestion>(predictions.length())
        val types = HashMap<String, List<String>>()
        for (i in 0 until predictions.length()) {
            val p = predictions.optJSONObject(i) ?: continue
            val placeId = p.text("place_id") ?: continue
            val formatting = p.optJSONObject("structured_formatting")
            val primary = formatting?.label("main_text")
                ?: p.label("description")?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue
            // A record parked on a placeholder is junk; offered without coordinates, its name
            // would also hide Photon's correctly placed copy. A record with no geometry stays.
            val location = coordinatesOf(p)
            if (location != null && isPlaceholder(location)) continue
            val sid = PREFIX + placeId
            types[sid] = stringsOf(p.optJSONArray("types"))
            out += Suggestion(
                id = sid,
                primary = primary,
                secondary = formatting?.label("secondary_text"),
                latitude = location?.latitude,
                longitude = location?.longitude
            )
        }
        suggestionTypes = types
        return out
    }

    override suspend fun resolve(suggestion: Suggestion): Place? {
        // A suggestion from the fallback provider: let the repository hand it back to that one.
        if (!suggestion.id.startsWith(PREFIX)) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Not an Ola suggestion")
        }
        val lat = suggestion.latitude
        val lng = suggestion.longitude
        if (lat != null && lng != null) {
            val types = suggestionTypes[suggestion.id].orEmpty()
            val match = PlaceCategories.fromOlaTypes(types)
            return Place(
                id = suggestion.id,
                name = suggestion.primary,
                category = match?.category,
                typeLabel = match?.typeLabel ?: labelFor(types),
                area = areaFromAddress(suggestion.secondary),
                latitude = lat,
                longitude = lng
            )
        }
        val json = call("details", "place_id=${enc(suggestion.id.removePrefix(PREFIX))}")
        val result = json.optJSONObject("result") ?: return null
        return placeFrom(result, fallbackName = suggestion.primary)
    }

    override suspend fun placeAt(point: GeoPoint): Place? {
        val json = call("reverse-geocode", "latlng=${latLng(point)}")
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            placeFrom(results.optJSONObject(i) ?: continue)?.let { return it }
        }
        return null
    }

    /** One GET; maps HTTP and body failures to [PlacesException] without ever quoting the URL. */
    private suspend fun call(endpoint: String, query: String): JSONObject {
        val url = "$BASE/places/v1/$endpoint?$query&api_key=${enc(apiKey)}"
        val response = try {
            http.get(url, mapOf("X-Request-Id" to requestId()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlacesException) {
            // Rebuilt without the cause: a lower-level message could quote the URL, and the key.
            throw PlacesException(e.kind, "Ola $endpoint failed (${e.cause?.javaClass?.simpleName ?: e.kind})")
        } catch (e: Exception) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Ola $endpoint failed (${e.javaClass.simpleName})")
        }
        if (response.code == 429) {
            throw PlacesException(PlacesException.Kind.QUOTA, "Ola $endpoint: HTTP 429")
        }
        if (response.code !in 200..299) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Ola $endpoint: HTTP ${response.code}")
        }
        return try {
            JSONObject(response.body)
        } catch (e: Exception) {
            throw PlacesException(PlacesException.Kind.UNAVAILABLE, "Ola $endpoint: invalid JSON")
        }
    }

    /** A details `result` or one reverse-geocode result. */
    private fun placeFrom(r: JSONObject, fallbackName: String? = null): Place? {
        val name = r.label("name") ?: fallbackName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val location = locationOf(r) ?: return null
        val types = stringsOf(r.optJSONArray("types"))
        val match = PlaceCategories.fromOlaTypes(types)
        val placeId = r.text("place_id") ?: "${location.latitude},${location.longitude}"
        return Place(
            id = PREFIX + placeId,
            name = name,
            category = match?.category,
            typeLabel = match?.typeLabel ?: labelFor(types),
            area = areaFromComponents(r.optJSONArray("address_components"), name),
            latitude = location.latitude,
            longitude = location.longitude
        )
    }

    /** The record's coordinates, or null when it has none or they sit on a placeholder point. */
    private fun locationOf(obj: JSONObject): GeoPoint? = coordinatesOf(obj)?.takeUnless(::isPlaceholder)

    private fun coordinatesOf(obj: JSONObject): GeoPoint? {
        val loc = obj.optJSONObject("geometry")?.optJSONObject("location") ?: return null
        val lat = loc.optDouble("lat")
        val lng = loc.optDouble("lng")
        if (lat.isNaN() || lng.isNaN()) return null
        return GeoPoint(lat, lng)
    }

    // Junk records sit a few metres off the placeholder, not exactly on it.
    private fun isPlaceholder(p: GeoPoint): Boolean =
        PLACEHOLDER_POINTS.any { PlaceText.metersBetween(it.latitude, it.longitude, p.latitude, p.longitude) < PLACEHOLDER_METERS }

    /** "Sublocality, City" from address components, e.g. "Shivaji Nagar, Bengaluru". */
    private fun areaFromComponents(components: JSONArray?, name: String): String? {
        if (components == null) return null
        val byType = HashMap<String, String>()
        for (i in 0 until components.length()) {
            val c = components.optJSONObject(i) ?: continue
            val longName = c.label("long_name") ?: continue
            stringsOf(c.optJSONArray("types")).forEach { byType.putIfAbsent(it, longName) }
        }
        val local = (byType["sublocality"] ?: byType["neighborhood"])?.takeUnless { it.equals(name, ignoreCase = true) }
        return PlaceText.cleanArea(listOfNotNull(local, byType["locality"]).joinToString(", "))
    }

    /**
     * "Locality, City" from an Ola address line, which ends "..., Locality, City, State[, PIN][, India]"
     * (the state sometimes carries the PIN: "Karnataka 560018").
     */
    private fun areaFromAddress(address: String?): String? {
        // Repeats go first, so "..., Shivajinagar, Bengaluru, Bengaluru, Karnataka" keeps both places.
        val parts = PlaceText.areaParts(address).toMutableList()
        while (parts.isNotEmpty() && (parts.last().equals("India", ignoreCase = true) || PIN.matches(parts.last()))) {
            parts.removeAt(parts.lastIndex)
        }
        if (parts.size >= 3) parts.removeAt(parts.lastIndex) // the state
        return parts.takeLast(2).joinToString(", ").ifEmpty { null }
    }

    private fun labelFor(types: List<String>): String {
        val type = types.firstOrNull { it !in GENERIC_TYPES } ?: return "Place"
        return type.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun stringsOf(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            if (array.isNull(i)) null else array.optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

    /** Display text: [text] with the HTML entities Ola leaves in names ("&amp;") decoded. */
    private fun JSONObject.label(key: String): String? =
        text(key)?.let { PlaceText.decodeEntities(it).trim() }?.takeIf { it.isNotEmpty() }

    private fun latLng(p: GeoPoint) = "${plain(p.latitude)},${plain(p.longitude)}"

    private fun plain(d: Double): String = BigDecimal.valueOf(d).toPlainString()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private companion object {
        const val BASE = "https://api.olamaps.io"
        const val PREFIX = "ola:"
        const val NEARBY_LIMIT = 50 // Ola's maximum
        const val MIN_QUERY_LENGTH = 2
        val PIN = Regex("""\p{Nd}{6}""")
        val GENERIC_TYPES = setOf(
            "establishment", "point_of_interest", "premise", "street_address", "route", "landmark", "food"
        )

        // Points Ola parks badly geocoded Bangalore records on (seen live: "ISKCON Temple",
        // "Madhapur Ganesh Temple", traders and people's names, each with a filler address),
        // and how close to one a record must be to count as parked there.
        val PLACEHOLDER_POINTS = listOf(GeoPoint(12.9715, 77.5945), GeoPoint(12.971599, 77.594563))
        const val PLACEHOLDER_METERS = 30.0
    }
}
