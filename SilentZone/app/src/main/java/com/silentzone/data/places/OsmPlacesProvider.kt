package com.silentzone.data.places

import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Free fallback provider: Overpass for nearby places, Photon for suggestions and reverse lookup. */
class OsmPlacesProvider(
    private val http: HttpClient,
    private val overpassMirrors: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter"
    ),
    private val photonBase: String = "https://photon.komoot.io"
) : PlacesProvider {

    override val id: String = "osm"

    /** Suggestion id -> humanised Photon osm_value, from the latest suggest() call. */
    @Volatile
    private var suggestionTypes: Map<String, String> = emptyMap()

    override suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place> {
        val query = buildQuery(center, radiusMeters, category)
        val elements = fetchElements(query)
        val places = ArrayList<Place>()
        for (i in 0 until elements.length()) {
            toPlace(elements.optJSONObject(i) ?: continue, category)?.let { places += it }
        }
        return places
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
            area = suggestion.secondary,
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

    private fun buildQuery(center: GeoPoint, radius: Int, category: String): String {
        val around = "(around:$radius,${center.latitude},${center.longitude})"
        val body = PlaceCategories.osmSelectors(category).joinToString("") { sel ->
            "node$sel$around;way$sel$around;relation$sel$around;"
        }
        return "[out:json][timeout:25];($body);out center tags;"
    }

    private suspend fun fetchElements(query: String): JSONArray {
        var sawQuota = false
        for (mirror in overpassMirrors) {
            try {
                val resp = http.postForm(mirror, mapOf("data" to query))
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
            http.get(url)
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

    private fun toPlace(el: JSONObject, requested: String): Place? {
        val tagsJson = el.optJSONObject("tags") ?: return null
        val tags = HashMap<String, String>()
        tagsJson.keys().forEach { k -> tags[k] = tagsJson.optString(k) }
        val name = tags["name"]?.trim().orEmpty()
        if (name.isEmpty()) return null
        val match = PlaceCategories.fromOsmTags(tags) ?: return null
        if (match.category != requested) return null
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
            area = area,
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
        return chosen.joinToString(", ").ifEmpty { null }
    }

    private fun humanise(value: String): String {
        val v = value.trim().replace('_', ' ')
        return if (v.isEmpty()) "Place" else v.replaceFirstChar { it.uppercase() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
