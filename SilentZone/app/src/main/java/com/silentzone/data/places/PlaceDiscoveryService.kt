package com.silentzone.data.places

import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.util.Log
import android.util.LruCache
import com.silentzone.data.model.CategoryRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

data class DiscoveredPlace(
    val id: String,
    val name: String,
    val categoryKey: String,
    val categoryLabel: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Int,
    val type: String
)

data class DiscoveredPoiCandidate(
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Int
)

data class ExactVenueResult(
    val name: String,
    val category: String,
    val addressLine: String = ""
)

/**
 * Resilient place discovery service combining OpenStreetMap Overpass,
 * Photon Geocoding API, and Android Geocoder with robust Regex pattern matching.
 */
class PlaceDiscoveryService {

    companion object {
        private const val TAG = "PlaceDiscoveryService"
        private val OVERPASS_SERVERS = listOf(
            "https://z.overpass-api.de/api/interpreter",
            "https://overpass-api.de/api/interpreter",
            "https://lz4.overpass-api.de/api/interpreter"
        )
        private const val NOMINATIM_URL = "https://nominatim.openstreetmap.org/search"
        private const val NOMINATIM_REVERSE_URL = "https://nominatim.openstreetmap.org/reverse"
        private const val PHOTON_URL = "https://photon.komoot.io/api/"
        private const val PHOTON_REVERSE_URL = "https://photon.komoot.io/reverse"

        // High-speed In-Memory LRU Caches for instant 0ms responses on repeated taps and queries
        private val poiCache = LruCache<String, List<DiscoveredPoiCandidate>>(64)
        private val searchCache = LruCache<String, List<DiscoveredPlace>>(64)
        private val reverseNameCache = LruCache<String, String>(64)

        // Comprehensive Regex Patterns for Flexible Place Matching & Regional Keywords
        val REGEX_WORSHIP = Regex("(?i).*(church|cathedral|chapel|basilica|parish|temple|mandir|kovil|mosque|masjid|gurdwara|synagogue|ashram|monastery|prayer\\s+hall|place\\s+of\\s+worship|kavu|kshetram|ambalam|shrine|juma|dargah|makam|madrasa|convent|seminary|matha|bhavan|st\\.?\\s+[a-z]+|saint\\s+[a-z]+).*")
        val REGEX_THEATER = Regex("(?i).*(cinema|theatre|theater|multiplex|cineplex|imax|picturehouse|movie|films|pvr|inox|cinepolis|talkies|screens).*")
        val REGEX_OFFICE = Regex("(?i).*(conference|convention|meeting|coworking|co-working|office|business\\s+center|business\\s+park|headquarters|auditorium|hall|bhavan|kendra|centre|center|chamber|corporation|panchayat|panchayath|municipality|taluk|collectorate|secretariat|complex|board|department|ministry|agency|bank|branch|financiers|fincorp|associates).*")
        val REGEX_CAFE = Regex("(?i).*(cafe|café|coffee|roasters|starbucks|tea\\s+house|tea\\s+lounge|espresso|bakery|bakers|bake\\s+house|bakes|tea\\s+stall|chai).*")
        val REGEX_LIBRARY = Regex("(?i).*(library|archive|reading\\s+room|book\\s+lounge|granthasala|reading\\s+club).*")
        val REGEX_COLLEGE = Regex("(?i).*(college|university|campus|academy|institute|polytechnic|school|hss|ghss|gvhss|vhss|lps|ups|glps|gups|vidyalaya|vidyapeeth|vidyaniketan|shiksha|gurukulam|kindergarten|playschool|nursery|iti|iit|iim|nit|institution|tuition).*")
        val REGEX_HEALTHCARE = Regex("(?i).*(hospital|clinic|infirmary|medical|health|doctor|dr\\.?\\s+|dental|dentist|dispensary|ayurveda|homeo|care|phc|chc|wellness|rehab|diagnostics|pharmacy|chemist|druggist|labs|laboratory|ayush|opticals|eye\\s+care).*")

        // Regex patterns to filter out invalid non-venue names (roads, plus codes, door numbers, pin codes)
        private val REGEX_DOOR = Regex("(?i)^#?[0-9]+[0-9/\\-\\.,\\s]*[a-z]?[0-9/\\-\\.,\\s]*$")
        private val REGEX_DOOR_PREFIX = Regex("(?i)^(door|house|plot|flat|room|building|no|ward|survey|sy)\\.?\\s*([a-z\\.]+\\s*)?#?\\d+.*")
        private val REGEX_HIGHWAY = Regex("(?i)^[A-Z]{1,3}\\s*\\d+$")
        private val REGEX_PURE_ROAD_END = Regex("(?i).*\\b(road|street|lane|avenue|highway|bypass|cross|junction|expressway|colony|nagar)\\s*$")
    }

    /**
     * Checks if a place name contains any legitimate venue or institutional keyword.
     */
    fun hasVenueKeyword(name: String): Boolean {
        val lower = name.lowercase()
        return REGEX_WORSHIP.matches(lower) ||
                REGEX_THEATER.matches(lower) ||
                REGEX_COLLEGE.matches(lower) ||
                REGEX_LIBRARY.matches(lower) ||
                REGEX_HEALTHCARE.matches(lower) ||
                REGEX_CAFE.matches(lower) ||
                REGEX_OFFICE.matches(lower) ||
                lower.contains("studio") ||
                lower.contains("shop") ||
                lower.contains("store") ||
                lower.contains("market") ||
                lower.contains("mall") ||
                lower.contains("boutique") ||
                lower.contains("house") ||
                lower.contains("hotel") ||
                lower.contains("restaurant") ||
                lower.contains("club")
    }

    /**
     * Scans for places matching the enabled categories within [radiusMeters] of the given coordinates.
     */
    suspend fun discoverNearbyQuietPlaces(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = 1500,
        enabledCategories: Set<String> = setOf(
            CategoryRule.CATEGORY_WORSHIP,
            CategoryRule.CATEGORY_THEATER,
            CategoryRule.CATEGORY_OFFICE,
            CategoryRule.CATEGORY_CAFE,
            CategoryRule.CATEGORY_LIBRARY,
            CategoryRule.CATEGORY_COLLEGE,
            CategoryRule.CATEGORY_HEALTHCARE
        ),
        context: Context? = null
    ): List<DiscoveredPlace> = withContext(Dispatchers.IO) {
        if (enabledCategories.isEmpty()) return@withContext emptyList()

        val userLoc = Location("").apply {
            this.latitude = latitude
            this.longitude = longitude
        }

        val allResults = mutableListOf<DiscoveredPlace>()

        coroutineScope {
            // 1. Primary: Fast Nominatim Bounded Viewbox Search
            val nominatimDeferred = async {
                queryNominatimParallel(latitude, longitude, radiusMeters, enabledCategories, userLoc)
            }

            // 2. Parallel: Overpass API query with robust server failover & expanded tags
            val overpassDeferred = async {
                queryOverpassApi(latitude, longitude, radiusMeters, enabledCategories, userLoc)
            }

            // 3. Parallel: Photon category queries
            val photonDeferred = async {
                queryPhotonParallel(latitude, longitude, radiusMeters, enabledCategories, userLoc)
            }

            // 4. Parallel: Device Geocoder check (strictly filtered for valid institution premises)
            val geocoderDeferred = async {
                if (context != null) {
                    checkDeviceGeocoder(context, latitude, longitude, radiusMeters, enabledCategories, userLoc)
                } else {
                    emptyList()
                }
            }

            val nominatimList = try { nominatimDeferred.await() } catch (e: Exception) { emptyList() }
            val overpassList = try { overpassDeferred.await() } catch (e: Exception) { emptyList() }
            val photonList = try { photonDeferred.await() } catch (e: Exception) { emptyList() }
            val geocoderList = try { geocoderDeferred.await() } catch (e: Exception) { emptyList() }

            allResults.addAll(nominatimList)
            allResults.addAll(overpassList)
            allResults.addAll(photonList)
            allResults.addAll(geocoderList)
        }

        // Deduplicate by proximity (< 45m) or exact name, keeping valid named venues
        val distinctPlaces = mutableListOf<DiscoveredPlace>()
        for (place in allResults) {
            if (place.distanceMeters > radiusMeters) continue
            if (isInvalidVenueName(place.name)) continue

            val isDuplicate = distinctPlaces.any { existing ->
                val dist = FloatArray(1)
                Location.distanceBetween(
                    existing.latitude, existing.longitude,
                    place.latitude, place.longitude,
                    dist
                )
                dist[0] < 45f || (existing.name.equals(place.name, ignoreCase = true) && dist[0] < 250f)
            }
            if (!isDuplicate) {
                distinctPlaces.add(place)
            }
        }

        return@withContext distinctPlaces.sortedBy { it.distanceMeters }
    }

    fun isInvalidVenueName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.length < 3) return true
        // Strict plus code filter
        if (trimmed.contains("+") || Regex("(?i)^[0-9a-z]{2,8}\\+[0-9a-z]{2,8}").containsMatchIn(trimmed)) return true
        // Raw coordinates or purely digits/symbols
        if (Regex("^[#0-9/\\-\\.,\\s]+$").matches(trimmed)) return true
        // Door numbers, house numbers, plot numbers
        if (REGEX_DOOR.matches(trimmed) || Regex("(?i)^[0-9]+/[0-9a-z]+").matches(trimmed) || REGEX_DOOR_PREFIX.matches(trimmed)) return true
        // Highway codes alone (e.g. NH 544, SH 51)
        if (REGEX_HIGHWAY.matches(trimmed)) return true
        // Plain generic roads or junctions without any venue keyword
        if (REGEX_PURE_ROAD_END.matches(trimmed) && !hasVenueKeyword(trimmed)) return true
        return false
    }

    fun isInvalidPoiName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.length < 2) return true
        if (trimmed.contains("+") || Regex("(?i)^[0-9a-z]{2,8}\\+[0-9a-z]{2,8}").containsMatchIn(trimmed)) return true
        if (Regex("^[#0-9/\\-\\.,\\s]+$").matches(trimmed)) return true
        if (REGEX_DOOR.matches(trimmed) || Regex("(?i)^[0-9]+/[0-9a-z]+").matches(trimmed) || REGEX_DOOR_PREFIX.matches(trimmed)) return true
        if (REGEX_HIGHWAY.matches(trimmed)) return true
        if (REGEX_PURE_ROAD_END.matches(trimmed) && !hasVenueKeyword(trimmed)) return true
        return false
    }

    /**
     * Instantly resolves building or venue name using in-memory LRU cache or local Android Geocoder (< 50ms).
     * Used by InteractiveMapPicker to immediately snap venue name without waiting for network round-trips.
     */
    fun fastLocalLookup(
        latitude: Double,
        longitude: Double,
        context: Context? = null
    ): String? {
        val cacheKey = "%.4f,%.4f".format(Locale.US, latitude, longitude)
        synchronized(reverseNameCache) {
            reverseNameCache.get(cacheKey)?.let { return it }
        }
        synchronized(poiCache) {
            poiCache.get(cacheKey)?.firstOrNull()?.let { return it.name }
        }
        if (context != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(latitude, longitude, 3)
                if (!addresses.isNullOrEmpty()) {
                    for (addr in addresses) {
                        val premises = addr.premises?.trim() ?: ""
                        if (premises.isNotBlank() && !isInvalidPoiName(premises)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, premises) }
                            return premises
                        }
                        val feature = addr.featureName?.trim() ?: ""
                        if (feature.isNotBlank() && !isInvalidPoiName(feature)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, feature) }
                            return feature
                        }
                    }
                }
            } catch (ignored: Exception) {}
        }
        return null
    }

    /**
     * Resolves the exact registered building, shop, or venue at the tapped point (tight precision, <= 25m).
     * Behavior mirrors Google Maps: identifies the exact premises or registered shop rather than
     * scanning 80m away or jumping to distant institutions.
     */
    suspend fun resolveExactTappedBuilding(
        latitude: Double,
        longitude: Double,
        context: Context? = null
    ): ExactVenueResult? = withContext(Dispatchers.IO) {
        val cacheKey = "%.4f,%.4f".format(Locale.US, latitude, longitude)
        synchronized(reverseNameCache) {
            val cachedName = reverseNameCache.get(cacheKey)
            if (cachedName != null) {
                return@withContext ExactVenueResult(cachedName, "Establishment")
            }
        }

        // 1. High-speed Photon reverse geocoder for exact OSM registered POI (< 1000ms)
        try {
            val url = URL("$PHOTON_REVERSE_URL?lat=$latitude&lon=$longitude")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1200
                readTimeout = 1200
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
                val root = JSONObject(response)
                val features = root.optJSONArray("features")
                if (features != null && features.length() > 0) {
                    for (i in 0 until features.length()) {
                        val feat = features.getJSONObject(i)
                        val props = feat.optJSONObject("properties") ?: continue
                        val name = props.optString("name", "").trim()
                        val osmKey = props.optString("osm_key", "")
                        val osmValue = props.optString("osm_value", "")
                        val street = props.optString("street", "")
                        val city = props.optString("city", "")

                        if (osmKey == "highway" || osmKey == "boundary" || osmKey == "place") continue
                        if (name.isNotBlank() && !isInvalidPoiName(name) && !name.equals(city, ignoreCase = true)) {
                            val cat = if (osmValue.isNotBlank()) {
                                osmValue.replace("_", " ").split(" ")
                                    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                            } else if (osmKey.isNotBlank()) {
                                osmKey.replaceFirstChar { it.uppercase() }
                            } else "Establishment"

                            val address = listOfNotNull(street.takeIf { it.isNotBlank() }, city.takeIf { it.isNotBlank() }).joinToString(", ")
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, name) }
                            return@withContext ExactVenueResult(name, cat, address)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Photon exact reverse lookup error: ${e.message}")
        }

        // 2. Fast Nominatim reverse lookup at zoom=19 for exact building/shop tags
        try {
            val nomUrl = URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$latitude&lon=$longitude&zoom=19&addressdetails=1")
            val conn = (nomUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1200
                readTimeout = 1200
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val root = JSONObject(response)
                val name = root.optString("name", "").trim()
                val category = root.optString("category", "").trim()
                val type = root.optString("type", "").trim()
                val address = root.optJSONObject("address")
                val cityOrTown = address?.optString("city", "")?.ifBlank {
                    address.optString("town", address.optString("village", ""))
                } ?: ""

                if (category != "place" && category != "boundary" && category != "highway") {
                    if (name.isNotBlank() && !isInvalidPoiName(name) && !name.equals(cityOrTown, ignoreCase = true)) {
                        val cat = if (type.isNotBlank()) {
                            type.replace("_", " ").split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                        } else if (category.isNotBlank()) {
                            category.replaceFirstChar { it.uppercase() }
                        } else "Building"
                        synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, name) }
                        return@withContext ExactVenueResult(name, cat)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Nominatim exact reverse error: ${e.message}")
        }

        // 3. Android Geocoder (< 50ms) - strictly rejecting city/town/locality names
        if (context != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(latitude, longitude, 4)
                if (!addresses.isNullOrEmpty()) {
                    for (addr in addresses) {
                        val locality = addr.locality?.trim() ?: ""
                        val subLocality = addr.subLocality?.trim() ?: ""
                        val admin = addr.adminArea?.trim() ?: ""
                        val country = addr.countryName?.trim() ?: ""

                        val premises = addr.premises?.trim() ?: ""
                        val isPremisesLocality = premises.equals(locality, ignoreCase = true) ||
                                premises.equals(subLocality, ignoreCase = true) ||
                                premises.equals(admin, ignoreCase = true) ||
                                premises.equals(country, ignoreCase = true)

                        if (premises.isNotBlank() && !isPremisesLocality && !isInvalidPoiName(premises)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, premises) }
                            val sub = listOfNotNull(addr.thoroughfare, addr.subLocality ?: addr.locality).joinToString(", ")
                            return@withContext ExactVenueResult(premises, "Building", sub)
                        }

                        val feature = addr.featureName?.trim() ?: ""
                        val isFeatureLocality = feature.equals(locality, ignoreCase = true) ||
                                feature.equals(subLocality, ignoreCase = true) ||
                                feature.equals(admin, ignoreCase = true) ||
                                feature.equals(country, ignoreCase = true)

                        if (feature.isNotBlank() && !isFeatureLocality && !isInvalidPoiName(feature)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, feature) }
                            val sub = listOfNotNull(addr.thoroughfare, addr.subLocality ?: addr.locality).joinToString(", ")
                            return@withContext ExactVenueResult(feature, "Establishment", sub)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Geocoder exact lookup failed: ${e.message}")
            }
        }

        // 4. Overpass candidate search (< 80m) for any registered shop/building near tap
        try {
            val nearby = lookupNearbyPoiCandidates(latitude, longitude, radiusMeters = 80, context = context)
            if (nearby.isNotEmpty()) {
                val best = nearby.first()
                synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, best.name) }
                return@withContext ExactVenueResult(best.name, best.category)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Nearby candidate fallback error: ${e.message}")
        }

        null
    }

    /**
     * Resolves all nearby registered POIs/buildings within [radiusMeters] of the given coordinate.
     * Default radius is 80m to capture registered shops, buildings, and venues near the tap.
     */
    suspend fun lookupNearbyPoiCandidates(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = 80,
        context: Context? = null
    ): List<DiscoveredPoiCandidate> = withContext(Dispatchers.IO) {
        val cacheKey = "%.4f,%.4f".format(Locale.US, latitude, longitude)
        synchronized(poiCache) {
            val cached = poiCache.get(cacheKey)
            if (cached != null) return@withContext cached
        }

        val candidates = mutableListOf<DiscoveredPoiCandidate>()

        // 1. Photon reverse lookup (< 1s) for authentic registered shops and venues
        try {
            val url = URL("$PHOTON_REVERSE_URL?lat=$latitude&lon=$longitude")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1200
                readTimeout = 1200
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val root = JSONObject(response)
                val features = root.optJSONArray("features")
                if (features != null) {
                    for (i in 0 until features.length()) {
                        val feat = features.getJSONObject(i)
                        val props = feat.optJSONObject("properties") ?: continue
                        val name = props.optString("name", "").trim()
                        val osmKey = props.optString("osm_key", "")
                        val city = props.optString("city", "")

                        if (osmKey == "highway" || osmKey == "boundary" || osmKey == "place") continue
                        if (name.isBlank() || isInvalidPoiName(name) || name.equals(city, ignoreCase = true)) continue

                        val geom = feat.optJSONObject("geometry")
                        val coords = geom?.optJSONArray("coordinates")
                        val eLon = coords?.optDouble(0) ?: longitude
                        val eLat = coords?.optDouble(1) ?: latitude

                        val dist = FloatArray(1)
                        Location.distanceBetween(latitude, longitude, eLat, eLon, dist)
                        val distInt = dist[0].roundToInt()
                        if (distInt > radiusMeters) continue

                        val rawCat = props.optString("osm_value", "").ifBlank { osmKey.ifBlank { "Establishment" } }
                        val categoryFormatted = rawCat.replace("_", " ").split(" ")
                            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

                        candidates.add(
                            DiscoveredPoiCandidate(
                                name = name,
                                category = categoryFormatted,
                                latitude = eLat,
                                longitude = eLon,
                                distanceMeters = distInt
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Photon candidate error: ${e.message}")
        }

        // 2. Android Geocoder candidates (< 100ms) - strictly rejecting locality/town names
        if (context != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(latitude, longitude, 4)
                if (!addresses.isNullOrEmpty()) {
                    for (addr in addresses) {
                        val locality = addr.locality?.trim() ?: ""
                        val subLocality = addr.subLocality?.trim() ?: ""
                        val admin = addr.adminArea?.trim() ?: ""
                        val country = addr.countryName?.trim() ?: ""

                        val name = (addr.premises?.trim()?.takeIf { it.isNotBlank() }
                            ?: addr.featureName?.trim()?.takeIf { it.isNotBlank() }) ?: continue

                        val isLocality = name.equals(locality, ignoreCase = true) ||
                                name.equals(subLocality, ignoreCase = true) ||
                                name.equals(admin, ignoreCase = true) ||
                                name.equals(country, ignoreCase = true)

                        if (!isLocality && !isInvalidPoiName(name)) {
                            candidates.add(
                                DiscoveredPoiCandidate(
                                    name = name,
                                    category = "Establishment",
                                    latitude = if (addr.latitude != 0.0) addr.latitude else latitude,
                                    longitude = if (addr.longitude != 0.0) addr.longitude else longitude,
                                    distanceMeters = 0
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Fast geocoder candidate lookup failed: ${e.message}")
            }
        }

        // 3. Overpass query around tap radius (bounded 1.5s timeout)
        try {
            val query = "[out:json][timeout:2];(nwr[\"name\"](around:$radiusMeters,$latitude,$longitude););out tags center 10;"
            val overpassUrl = OVERPASS_SERVERS.first()
            val url = URL(overpassUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1500
                readTimeout = 1500
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            OutputStreamWriter(conn.outputStream).use { it.write("data=" + URLEncoder.encode(query, "UTF-8")) }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val root = JSONObject(responseText)
                val elements = root.optJSONArray("elements")
                if (elements != null) {
                    for (i in 0 until elements.length()) {
                        val elem = elements.getJSONObject(i)
                        val tags = elem.optJSONObject("tags") ?: continue
                        val name = tags.optString("name", "").trim()
                        if (name.isBlank() || isInvalidPoiName(name)) continue
                        if (tags.has("highway") || tags.has("admin_level")) continue

                        val eLat = if (elem.has("lat")) elem.optDouble("lat") else elem.optJSONObject("center")?.optDouble("lat") ?: 0.0
                        val eLon = if (elem.has("lon")) elem.optDouble("lon") else elem.optJSONObject("center")?.optDouble("lon") ?: 0.0
                        if (eLat == 0.0 && eLon == 0.0) continue

                        val dist = FloatArray(1)
                        Location.distanceBetween(latitude, longitude, eLat, eLon, dist)
                        val distInt = dist[0].roundToInt()
                        if (distInt > radiusMeters) continue

                        val rawCat = tags.optString("shop", "").ifBlank {
                            tags.optString("amenity", "").ifBlank {
                                tags.optString("building", "").ifBlank {
                                    tags.optString("office", "Establishment")
                                }
                            }
                        }
                        val categoryFormatted = rawCat.replace("_", " ").split(" ")
                            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

                        candidates.add(
                            DiscoveredPoiCandidate(
                                name = name,
                                category = categoryFormatted,
                                latitude = eLat,
                                longitude = eLon,
                                distanceMeters = distInt
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed candidate lookup: ${e.message}")
        }

        // Deduplicate candidates by name and sort by proximity
        val distinct = mutableListOf<DiscoveredPoiCandidate>()
        for (c in candidates.sortedBy { it.distanceMeters }) {
            val exists = distinct.any { it.name.equals(c.name, ignoreCase = true) }
            if (!exists) distinct.add(c)
        }

        synchronized(poiCache) {
            poiCache.put(cacheKey, distinct)
        }
        if (distinct.isNotEmpty()) {
            synchronized(reverseNameCache) {
                reverseNameCache.put(cacheKey, distinct.first().name)
            }
        }
        return@withContext distinct
    }

    /**
     * Resolves a named building, venue, or POI at or near the given coordinate.
     * Uses in-memory cache (0ms), local Android Geocoder (< 80ms), and fast Photon fallbacks.
     */
    suspend fun reverseLookupPoi(
        latitude: Double,
        longitude: Double,
        context: Context? = null
    ): String? = withContext(Dispatchers.IO) {
        val cacheKey = "%.4f,%.4f".format(Locale.US, latitude, longitude)
        synchronized(reverseNameCache) {
            val cached = reverseNameCache.get(cacheKey)
            if (cached != null) return@withContext cached
        }

        // Step 1: Fast local Geocoder check first (< 80ms)
        if (context != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(latitude, longitude, 3)
                if (!addresses.isNullOrEmpty()) {
                    for (addr in addresses) {
                        val premises = addr.premises?.trim() ?: ""
                        if (premises.isNotBlank() && !isInvalidVenueName(premises)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, premises) }
                            return@withContext premises
                        }
                        val feature = addr.featureName?.trim() ?: ""
                        if (feature.isNotBlank() && !isInvalidVenueName(feature)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, feature) }
                            return@withContext feature
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Geocoder reverse lookup failed: ${e.message}")
            }
        }

        // Step 2: Photon Reverse Geocoding
        try {
            val url = URL("$PHOTON_REVERSE_URL?lat=$latitude&lon=$longitude")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2000
                readTimeout = 2500
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
                val root = JSONObject(response)
                val features = root.optJSONArray("features")
                if (features != null && features.length() > 0) {
                    for (i in 0 until features.length()) {
                        val feat = features.getJSONObject(i)
                        val props = feat.optJSONObject("properties") ?: continue
                        val name = props.optString("name", "").trim()
                        if (name.isNotBlank() && !isInvalidVenueName(name)) {
                            synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, name) }
                            return@withContext name
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Photon reverse lookup failed: ${e.message}")
        }

        // Step 3: Nominatim Reverse Geocoding
        try {
            val url = URL("$NOMINATIM_REVERSE_URL?format=json&lat=$latitude&lon=$longitude&zoom=18&addressdetails=1")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2000
                readTimeout = 2500
                setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android; contact@silentzone.app)")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val root = JSONObject(response)
                val name = root.optString("name", "").trim()
                if (name.isNotBlank() && !isInvalidVenueName(name)) {
                    synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, name) }
                    return@withContext name
                }
                val address = root.optJSONObject("address")
                if (address != null) {
                    val building = address.optString("building", "").trim()
                    val amenity = address.optString("amenity", "").trim()
                    val placeOfWorship = address.optString("place_of_worship", "").trim()
                    val candidate = building.ifBlank { amenity.ifBlank { placeOfWorship } }
                    if (candidate.isNotBlank() && !isInvalidVenueName(candidate)) {
                        synchronized(reverseNameCache) { reverseNameCache.put(cacheKey, candidate) }
                        return@withContext candidate
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Nominatim reverse lookup failed: ${e.message}")
        }

        return@withContext null
    }

    private suspend fun queryNominatimParallel(
        lat: Double,
        lon: Double,
        radiusMeters: Int,
        enabledCategories: Set<String>,
        userLoc: Location
    ): List<DiscoveredPlace> = coroutineScope {
        val deltaLat = radiusMeters / 111000.0
        val deltaLon = radiusMeters / (111000.0 * kotlin.math.cos(Math.toRadians(lat)))
        val minLon = lon - deltaLon
        val maxLon = lon + deltaLon
        val minLat = lat - deltaLat
        val maxLat = lat + deltaLat
        val viewbox = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", minLon, maxLat, maxLon, minLat)

        val searchTerms = mutableListOf<Pair<String, String>>()
        if (enabledCategories.contains(CategoryRule.CATEGORY_WORSHIP)) {
            searchTerms.add("church" to CategoryRule.CATEGORY_WORSHIP)
            searchTerms.add("temple" to CategoryRule.CATEGORY_WORSHIP)
            searchTerms.add("mosque" to CategoryRule.CATEGORY_WORSHIP)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_THEATER)) {
            searchTerms.add("cinema" to CategoryRule.CATEGORY_THEATER)
            searchTerms.add("theatre" to CategoryRule.CATEGORY_THEATER)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_OFFICE)) {
            searchTerms.add("office" to CategoryRule.CATEGORY_OFFICE)
            searchTerms.add("conference" to CategoryRule.CATEGORY_OFFICE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_CAFE)) {
            searchTerms.add("cafe" to CategoryRule.CATEGORY_CAFE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_LIBRARY)) {
            searchTerms.add("library" to CategoryRule.CATEGORY_LIBRARY)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_COLLEGE)) {
            searchTerms.add("college" to CategoryRule.CATEGORY_COLLEGE)
            searchTerms.add("school" to CategoryRule.CATEGORY_COLLEGE)
            searchTerms.add("university" to CategoryRule.CATEGORY_COLLEGE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_HEALTHCARE)) {
            searchTerms.add("hospital" to CategoryRule.CATEGORY_HEALTHCARE)
            searchTerms.add("clinic" to CategoryRule.CATEGORY_HEALTHCARE)
        }

        val deferredList = searchTerms.map { (term, categoryKey) ->
            async {
                val results = mutableListOf<DiscoveredPlace>()
                var conn: HttpURLConnection? = null
                try {
                    val encoded = URLEncoder.encode(term, "UTF-8")
                    val url = URL("$NOMINATIM_URL?q=$encoded&format=json&bounded=1&viewbox=$viewbox&limit=15")
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 3500
                        readTimeout = 4000
                        setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android; contact@silentzone.app)")
                    }
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                        val arr = org.json.JSONArray(text)
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val osmClass = obj.optString("class", "")
                            if (osmClass == "highway" || osmClass == "boundary" || osmClass == "place") continue

                            val pLat = obj.optDouble("lat", 0.0)
                            val pLon = obj.optDouble("lon", 0.0)
                            if (pLat == 0.0 && pLon == 0.0) continue

                            val displayName = obj.optString("display_name", "")
                            val rawName = obj.optString("name", "").ifBlank {
                                displayName.split(",").firstOrNull()?.trim() ?: ""
                            }
                            if (rawName.isBlank() || isInvalidVenueName(rawName)) continue

                            val pLoc = Location("").apply {
                                latitude = pLat
                                longitude = pLon
                            }
                            val dist = userLoc.distanceTo(pLoc).roundToInt()
                            if (dist > radiusMeters) continue

                            val osmId = obj.optLong("osm_id", System.currentTimeMillis() + i)
                            val osmType = obj.optString("type", term)
                            val (catKey, catLabel) = classifyPlace(rawName, "amenity", osmType, categoryKey)
                            val finalCatKey = catKey.ifBlank { categoryKey }
                            val finalCatLabel = catLabel.ifBlank { getCategoryLabel(categoryKey) }

                            results.add(
                                DiscoveredPlace(
                                    id = "nom_${finalCatKey}_${osmId}_$i",
                                    name = rawName,
                                    categoryKey = finalCatKey,
                                    categoryLabel = finalCatLabel,
                                    latitude = pLat,
                                    longitude = pLon,
                                    distanceMeters = dist,
                                    type = osmType
                                )
                            )
                        }
                    }
                } catch (ignored: Exception) {
                } finally {
                    try { conn?.disconnect() } catch (ignored: Exception) {}
                }
                results
            }
        }
        deferredList.awaitAll().flatten()
    }

    private suspend fun queryPhotonParallel(
        lat: Double,
        lon: Double,
        radius: Int,
        enabledCategories: Set<String>,
        userLoc: Location
    ): List<DiscoveredPlace> = coroutineScope {
        val searchTasks = mutableListOf<Pair<String, String>>()

        if (enabledCategories.contains(CategoryRule.CATEGORY_WORSHIP)) {
            searchTasks.add("church" to CategoryRule.CATEGORY_WORSHIP)
            searchTasks.add("temple" to CategoryRule.CATEGORY_WORSHIP)
            searchTasks.add("mosque" to CategoryRule.CATEGORY_WORSHIP)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_THEATER)) {
            searchTasks.add("cinema" to CategoryRule.CATEGORY_THEATER)
            searchTasks.add("theatre" to CategoryRule.CATEGORY_THEATER)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_OFFICE)) {
            searchTasks.add("office" to CategoryRule.CATEGORY_OFFICE)
            searchTasks.add("conference" to CategoryRule.CATEGORY_OFFICE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_CAFE)) {
            searchTasks.add("cafe" to CategoryRule.CATEGORY_CAFE)
            searchTasks.add("coffee" to CategoryRule.CATEGORY_CAFE)
            searchTasks.add("bakery" to CategoryRule.CATEGORY_CAFE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_LIBRARY)) {
            searchTasks.add("library" to CategoryRule.CATEGORY_LIBRARY)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_COLLEGE)) {
            searchTasks.add("college" to CategoryRule.CATEGORY_COLLEGE)
            searchTasks.add("school" to CategoryRule.CATEGORY_COLLEGE)
            searchTasks.add("university" to CategoryRule.CATEGORY_COLLEGE)
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_HEALTHCARE)) {
            searchTasks.add("hospital" to CategoryRule.CATEGORY_HEALTHCARE)
            searchTasks.add("clinic" to CategoryRule.CATEGORY_HEALTHCARE)
        }

        val deferredList = searchTasks.map { (term, defaultCategory) ->
            async {
                val results = mutableListOf<DiscoveredPlace>()
                var connection: HttpURLConnection? = null
                try {
                    val encoded = URLEncoder.encode(term, "UTF-8")
                    val url = URL("$PHOTON_URL?q=$encoded&lat=$lat&lon=$lon&limit=10")
                    connection = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 4000
                        readTimeout = 4000
                        setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
                    }
                    if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                        val text = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
                        results.addAll(parsePhotonResponse(text, userLoc, radius, defaultCategory))
                    }
                } catch (ignored: Exception) {
                } finally {
                    try { connection?.disconnect() } catch (ignored: Exception) {}
                }
                results
            }
        }

        deferredList.awaitAll().flatten()
    }

    private fun parsePhotonResponse(
        jsonStr: String,
        userLocation: Location,
        maxRadiusMeters: Int,
        fallbackCategory: String
    ): List<DiscoveredPlace> {
        val list = mutableListOf<DiscoveredPlace>()
        try {
            val root = JSONObject(jsonStr)
            val features = root.optJSONArray("features") ?: return emptyList()

            for (i in 0 until features.length()) {
                val feature = features.getJSONObject(i)
                val properties = feature.optJSONObject("properties") ?: continue
                val geometry = feature.optJSONObject("geometry") ?: continue
                val coords = geometry.optJSONArray("coordinates") ?: continue

                val lon = coords.optDouble(0)
                val lat = coords.optDouble(1)
                if (lat == 0.0 && lon == 0.0) continue

                val rawName = properties.optString("name", "").trim()
                if (rawName.isBlank() || isInvalidVenueName(rawName)) continue

                val osmKey = properties.optString("osm_key", "")
                if (osmKey == "highway" || osmKey == "boundary" || osmKey == "place") continue

                val placeLoc = Location("").apply {
                    this.latitude = lat
                    this.longitude = lon
                }
                val distMeters = userLocation.distanceTo(placeLoc).roundToInt()
                if (distMeters > maxRadiusMeters) continue

                val osmValue = properties.optString("osm_value", "")
                val (catKey, catLabel) = classifyPlace(rawName, osmKey, osmValue, fallbackCategory)

                if (catKey.isBlank()) continue

                val osmId = properties.optLong("osm_id", System.currentTimeMillis() + i)
                list.add(
                    DiscoveredPlace(
                        id = "photon_${catKey}_${osmId}_$i",
                        name = rawName,
                        categoryKey = catKey,
                        categoryLabel = catLabel,
                        latitude = lat,
                        longitude = lon,
                        distanceMeters = distMeters,
                        type = osmValue.ifBlank { catKey }
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing Photon JSON", e)
        }
        return list
    }

    private fun queryOverpassApi(
        lat: Double,
        lon: Double,
        radius: Int,
        enabledCategories: Set<String>,
        userLoc: Location
    ): List<DiscoveredPlace> {
        val statements = mutableListOf<String>()

        if (enabledCategories.contains(CategoryRule.CATEGORY_WORSHIP)) {
            statements.add("""nwr["amenity"="place_of_worship"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"~"church|temple|mosque|chapel|cathedral|gurdwara|synagogue"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_THEATER)) {
            statements.add("""nwr["amenity"~"cinema|theatre"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"~"cinema|theatre"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_OFFICE)) {
            statements.add("""nwr["office"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["amenity"~"conference_centre|community_centre|coworking_space|townhall|bank"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"="office"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_CAFE)) {
            statements.add("""nwr["amenity"~"cafe|coffee_shop|internet_cafe"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_LIBRARY)) {
            statements.add("""nwr["amenity"="library"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"="library"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_COLLEGE)) {
            statements.add("""nwr["amenity"~"college|university|school|kindergarten|driving_school"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"~"college|university|school"](around:$radius,$lat,$lon);""")
        }
        if (enabledCategories.contains(CategoryRule.CATEGORY_HEALTHCARE)) {
            statements.add("""nwr["amenity"~"hospital|clinic|doctors|dentist|pharmacy"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["healthcare"](around:$radius,$lat,$lon);""")
            statements.add("""nwr["building"="hospital"](around:$radius,$lat,$lon);""")
        }

        if (statements.isEmpty()) return emptyList()

        val queryBody = buildString {
            append("[out:json][timeout:10];(")
            for (st in statements) {
                append(st)
            }
            append(");out center tags 120;")
        }

        for (endpoint in OVERPASS_SERVERS) {
            var connection: HttpURLConnection? = null
            try {
                val url = URL(endpoint)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3500
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android; OpenStreetMap)")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }

                val postData = "data=" + URLEncoder.encode(queryBody, "UTF-8")
                OutputStreamWriter(connection.outputStream).use { it.write(postData) }

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
                    val parsed = parseOverpassJson(response, userLoc, radius, enabledCategories)
                    if (parsed.isNotEmpty()) {
                        return parsed
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Overpass server query error on $endpoint: ${e.message}")
            } finally {
                try { connection?.disconnect() } catch (ignored: Exception) {}
            }
        }
        return emptyList()
    }

    private fun parseOverpassJson(
        jsonStr: String,
        userLoc: Location,
        maxRadius: Int,
        enabledCategories: Set<String>
    ): List<DiscoveredPlace> {
        val list = mutableListOf<DiscoveredPlace>()
        try {
            val root = JSONObject(jsonStr)
            val elements = root.optJSONArray("elements") ?: return emptyList()

            for (i in 0 until elements.length()) {
                val element = elements.getJSONObject(i)
                val tags = element.optJSONObject("tags") ?: continue

                val placeLat: Double
                val placeLon: Double
                if (element.has("lat") && element.has("lon")) {
                    placeLat = element.optDouble("lat", 0.0)
                    placeLon = element.optDouble("lon", 0.0)
                } else if (element.has("center")) {
                    val center = element.getJSONObject("center")
                    placeLat = center.optDouble("lat", 0.0)
                    placeLon = center.optDouble("lon", 0.0)
                } else {
                    continue
                }

                if (placeLat == 0.0 && placeLon == 0.0) continue

                val rawName = tags.optString("name", "").trim().ifBlank {
                    tags.optString("name:en", "").trim()
                }

                // Reject unnamed nodes / ways or pure door numbers/plus codes
                if (rawName.isBlank() || isInvalidVenueName(rawName)) continue

                val placeLoc = Location("").apply {
                    this.latitude = placeLat
                    this.longitude = placeLon
                }
                val distMeters = userLoc.distanceTo(placeLoc).roundToInt()
                if (distMeters > maxRadius) continue

                val amenity = tags.optString("amenity", "")
                val office = tags.optString("office", "")
                val healthcare = tags.optString("healthcare", "")
                val building = tags.optString("building", "")
                val shop = tags.optString("shop", "")

                val (osmKey, osmValue) = when {
                    amenity.isNotBlank() -> "amenity" to amenity
                    office.isNotBlank() -> "office" to office
                    healthcare.isNotBlank() -> "healthcare" to healthcare
                    building.isNotBlank() -> "building" to building
                    shop.isNotBlank() -> "shop" to shop
                    else -> "" to ""
                }

                val (catKey, catLabel) = classifyPlace(rawName, osmKey, osmValue, "")
                if (catKey.isBlank() || !enabledCategories.contains(catKey)) continue

                val osmId = element.optLong("id", System.currentTimeMillis() + i)
                val osmType = element.optString("type", "node")

                list.add(
                    DiscoveredPlace(
                        id = "osm_${osmType}_${osmId}",
                        name = rawName,
                        categoryKey = catKey,
                        categoryLabel = catLabel,
                        latitude = placeLat,
                        longitude = placeLon,
                        distanceMeters = distMeters,
                        type = osmValue.ifBlank { catKey }
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing Overpass JSON", e)
        }
        return list
    }

    private fun checkDeviceGeocoder(
        context: Context,
        lat: Double,
        lon: Double,
        radius: Int,
        enabledCategories: Set<String>,
        userLoc: Location
    ): List<DiscoveredPlace> {
        val list = mutableListOf<DiscoveredPlace>()
        try {
            if (!Geocoder.isPresent()) return emptyList()
            val geocoder = Geocoder(context, Locale.getDefault())

            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(lat, lon, 6) ?: return emptyList()
            for ((index, address) in addresses.withIndex()) {
                val featureName = address.featureName ?: ""
                val premises = address.premises ?: ""

                // Only evaluate valid building premises that are not roads or plus codes
                val candidateName = when {
                    premises.isNotBlank() && !isInvalidVenueName(premises) -> premises
                    featureName.isNotBlank() && !isInvalidVenueName(featureName) -> featureName
                    else -> ""
                }

                if (candidateName.isNotBlank()) {
                    // MUST match a genuine category regex (e.g. Church, Theater, Library, Hospital)
                    val (catKey, catLabel) = classifyPlace(candidateName, "", "", "")
                    if (catKey.isNotBlank() && enabledCategories.contains(catKey)) {
                        val placeLoc = Location("").apply {
                            this.latitude = address.latitude
                            this.longitude = address.longitude
                        }
                        val dist = userLoc.distanceTo(placeLoc).roundToInt()
                        if (dist <= radius) {
                            list.add(
                                DiscoveredPlace(
                                    id = "geocoder_${System.currentTimeMillis()}_$index",
                                    name = candidateName,
                                    categoryKey = catKey,
                                    categoryLabel = catLabel,
                                    latitude = address.latitude,
                                    longitude = address.longitude,
                                    distanceMeters = dist,
                                    type = "geocoder_premise"
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Device geocoder error: ${e.message}")
        }
        return list
    }

    /**
     * Regex and tag-based classifier matching registered venue names and OSM tags.
     */
    fun classifyPlace(name: String, osmKey: String, osmValue: String, fallbackCategory: String): Pair<String, String> {
        val lowerName = name.lowercase()
        val lowerVal = osmValue.lowercase()

        val isWorship = REGEX_WORSHIP.matches(lowerName) ||
                lowerVal in listOf("place_of_worship", "church", "temple", "mosque", "cathedral", "chapel", "shrine", "gurdwara", "synagogue", "ashram", "monastery") ||
                (osmKey == "building" && lowerVal in listOf("church", "temple", "mosque", "chapel", "cathedral", "gurdwara", "synagogue"))

        val isTheater = REGEX_THEATER.matches(lowerName) ||
                lowerVal in listOf("cinema", "theatre", "theater", "multiplex") ||
                (osmKey == "building" && lowerVal in listOf("cinema", "theatre"))

        val isCollege = REGEX_COLLEGE.matches(lowerName) ||
                lowerVal in listOf("college", "university", "school", "kindergarten", "academy", "educational_institution", "driving_school", "tutoring", "training") ||
                (osmKey == "building" && lowerVal in listOf("college", "university", "school", "kindergarten")) ||
                (osmKey == "office" && lowerVal in listOf("educational_institution", "school", "college", "tutoring", "training"))

        val isHealthcare = REGEX_HEALTHCARE.matches(lowerName) ||
                osmKey == "healthcare" ||
                lowerVal in listOf("hospital", "clinic", "doctors", "dentist", "pharmacy", "health_centre", "dispensary", "physiotherapist", "medical_center", "laboratory", "nursing_home") ||
                (osmKey == "building" && lowerVal in listOf("hospital", "clinic"))

        val isOffice = REGEX_OFFICE.matches(lowerName) ||
                osmKey == "office" ||
                lowerVal in listOf("conference_centre", "community_centre", "coworking_space", "coworking", "office", "townhall", "government", "administrative", "ngo", "association", "civic", "bank", "financial", "company", "insurance", "accountant", "political_party", "yes") ||
                (osmKey == "building" && lowerVal in listOf("office", "commercial", "civic", "government"))

        val isCafe = REGEX_CAFE.matches(lowerName) ||
                lowerVal in listOf("cafe", "coffee_shop", "tea_shop", "bakery", "pastry", "internet_cafe") ||
                (osmKey == "shop" && lowerVal in listOf("coffee", "tea", "bakery", "pastry"))

        val isLibrary = REGEX_LIBRARY.matches(lowerName) ||
                lowerVal in listOf("library", "archive", "public_bookcase", "reading_room") ||
                (osmKey == "building" && lowerVal == "library")

        return when {
            isWorship -> {
                val label = when {
                    lowerName.contains("church") || lowerName.contains("cathedral") || lowerName.contains("chapel") || lowerName.contains("parish") || lowerName.contains("st.") || lowerName.contains("saint") || lowerVal == "church" -> "Church"
                    lowerName.contains("temple") || lowerName.contains("mandir") || lowerName.contains("kovil") || lowerName.contains("kavu") || lowerName.contains("ambalam") || lowerName.contains("kshetram") || lowerVal == "temple" -> "Temple"
                    lowerName.contains("mosque") || lowerName.contains("masjid") || lowerName.contains("juma") || lowerName.contains("dargah") || lowerVal == "mosque" -> "Mosque"
                    else -> "Place of Worship"
                }
                CategoryRule.CATEGORY_WORSHIP to label
            }
            isTheater -> {
                val label = if (lowerName.contains("cinema") || lowerName.contains("multiplex") || lowerName.contains("imax") || lowerVal == "cinema") "Cinema" else "Theater"
                CategoryRule.CATEGORY_THEATER to label
            }
            isCollege -> {
                val label = if (lowerName.contains("university") || lowerVal == "university") "University" else "College"
                CategoryRule.CATEGORY_COLLEGE to label
            }
            isHealthcare -> {
                CategoryRule.CATEGORY_HEALTHCARE to "Healthcare / Hospital"
            }
            isOffice -> {
                val label = if (lowerName.contains("meeting") || lowerName.contains("conference") || lowerVal == "conference_centre") "Meeting Area" else "Office"
                CategoryRule.CATEGORY_OFFICE to label
            }
            isCafe -> {
                CategoryRule.CATEGORY_CAFE to "Cafe"
            }
            isLibrary -> {
                CategoryRule.CATEGORY_LIBRARY to "Library"
            }
            fallbackCategory.isNotBlank() -> {
                fallbackCategory to getCategoryLabel(fallbackCategory)
            }
            else -> {
                "" to ""
            }
        }
    }

    suspend fun searchPlaceByName(query: String, context: Context? = null): List<DiscoveredPlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        val cacheKey = trimmed.lowercase(Locale.ROOT)
        synchronized(searchCache) {
            val cached = searchCache.get(cacheKey)
            if (cached != null) return@withContext cached
        }

        coroutineScope {
            // 1. Android Geocoder search (fast local device resolution)
            val deferredGeocoder = async {
                val geoResults = mutableListOf<DiscoveredPlace>()
                if (context != null && Geocoder.isPresent()) {
                    try {
                        val geocoder = Geocoder(context, Locale.getDefault())
                        @Suppress("DEPRECATION")
                        val addresses = geocoder.getFromLocationName(trimmed, 6)
                        if (!addresses.isNullOrEmpty()) {
                            for ((idx, addr) in addresses.withIndex()) {
                                val pLat = addr.latitude
                                val pLon = addr.longitude
                                if (pLat == 0.0 && pLon == 0.0) continue

                                val feature = addr.featureName?.trim() ?: ""
                                val premises = addr.premises?.trim() ?: ""
                                val thoroughfare = addr.thoroughfare?.trim() ?: ""
                                val locality = addr.locality?.trim() ?: ""

                                val venueName = premises.ifBlank { feature.ifBlank { thoroughfare } }
                                if (venueName.isBlank() || isInvalidVenueName(venueName)) continue

                                val fullDisplayName = buildString {
                                    append(venueName)
                                    if (locality.isNotBlank() && locality != venueName) {
                                        append(", ").append(locality)
                                    }
                                }

                                val (catKey, catLabel) = classifyPlace(venueName, "amenity", "", "CUSTOM")
                                geoResults.add(
                                    DiscoveredPlace(
                                        id = "geosearch_${System.currentTimeMillis()}_$idx",
                                        name = fullDisplayName,
                                        categoryKey = catKey.ifBlank { "CUSTOM" },
                                        categoryLabel = catLabel.ifBlank { "Selected Location" },
                                        latitude = pLat,
                                        longitude = pLon,
                                        distanceMeters = 0,
                                        type = "establishment"
                                    )
                                )
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Geocoder search failed: ${e.message}")
                    }
                }
                geoResults
            }

            // 2. Photon search (OSM global POIs)
            val deferredPhoton = async {
                var connection: HttpURLConnection? = null
                try {
                    val encodedQuery = URLEncoder.encode(trimmed, "UTF-8")
                    val url = URL("$PHOTON_URL?q=$encodedQuery&limit=10")
                    connection = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 3000
                        readTimeout = 3000
                        setRequestProperty("User-Agent", "HushSilentZone/1.0 (Android)")
                    }

                    if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                        val responseText = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
                        return@async parsePhotonSearchResults(responseText)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Search error for '$trimmed'", e)
                } finally {
                    try { connection?.disconnect() } catch (ignored: Exception) {}
                }
                emptyList<DiscoveredPlace>()
            }

            val geoList = deferredGeocoder.await()
            val photonList = deferredPhoton.await()

            // Combine and deduplicate
            val combined = mutableListOf<DiscoveredPlace>()
            combined.addAll(geoList)
            for (p in photonList) {
                val exists = combined.any { it.name.equals(p.name, ignoreCase = true) }
                if (!exists) combined.add(p)
            }

            synchronized(searchCache) {
                searchCache.put(cacheKey, combined)
            }
            combined
        }
    }

    private fun parsePhotonSearchResults(jsonStr: String): List<DiscoveredPlace> {
        val list = mutableListOf<DiscoveredPlace>()
        try {
            val root = JSONObject(jsonStr)
            val features = root.optJSONArray("features") ?: return emptyList()

            for (i in 0 until features.length()) {
                val feature = features.getJSONObject(i)
                val properties = feature.optJSONObject("properties") ?: continue
                val geometry = feature.optJSONObject("geometry") ?: continue
                val coords = geometry.optJSONArray("coordinates") ?: continue

                val lon = coords.optDouble(0)
                val lat = coords.optDouble(1)
                if (lat == 0.0 && lon == 0.0) continue

                val rawName = properties.optString("name", "").trim()
                val street = properties.optString("street", "").trim()
                val city = properties.optString("city", "").trim()
                val country = properties.optString("country", "").trim()

                val displayName = buildString {
                    if (rawName.isNotEmpty()) append(rawName)
                    if (street.isNotEmpty() && street != rawName) {
                        if (isNotEmpty()) append(", ")
                        append(street)
                    }
                    if (city.isNotEmpty()) {
                        if (isNotEmpty()) append(", ")
                        append(city)
                    }
                    if (country.isNotEmpty()) {
                        if (isNotEmpty()) append(", ")
                        append(country)
                    }
                }.ifBlank { "Location ($lat, $lon)" }

                val osmKey = properties.optString("osm_key", "")
                val osmValue = properties.optString("osm_value", "")
                val (catKey, catLabel) = classifyPlace(rawName.ifBlank { displayName }, osmKey, osmValue, "CUSTOM")

                val osmId = properties.optLong("osm_id", System.currentTimeMillis() + i)
                list.add(
                    DiscoveredPlace(
                        id = "search_${osmId}_$i",
                        name = displayName,
                        categoryKey = catKey.ifBlank { "CUSTOM" },
                        categoryLabel = catLabel.ifBlank { "Selected Location" },
                        latitude = lat,
                        longitude = lon,
                        distanceMeters = 0,
                        type = osmValue
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing search JSON", e)
        }
        return list
    }

    fun getCategoryLabel(categoryKey: String): String {
        return when (categoryKey) {
            CategoryRule.CATEGORY_WORSHIP -> "Places of Worship"
            CategoryRule.CATEGORY_THEATER -> "Theaters & Cinemas"
            CategoryRule.CATEGORY_OFFICE -> "Meeting Areas & Offices"
            CategoryRule.CATEGORY_CAFE -> "Cafes & Study Lounges"
            CategoryRule.CATEGORY_LIBRARY -> "Libraries & Archives"
            CategoryRule.CATEGORY_COLLEGE -> "Colleges & Universities"
            CategoryRule.CATEGORY_HEALTHCARE -> "Hospitals & Medical Centers"
            else -> "Silent Place"
        }
    }
}
