package com.silentzone.data.places

/**
 * A source of places. All functions throw [PlacesException] on failure and never
 * swallow CancellationException.
 */
interface PlacesProvider {
    /** "ola" or "osm", for attribution and logs. */
    val id: String

    suspend fun nearby(center: GeoPoint, radiusMeters: Int, category: String): List<Place>

    suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion>

    suspend fun resolve(suggestion: Suggestion): Place?

    /** Reverse lookup for the dropped pin. */
    suspend fun placeAt(point: GeoPoint): Place?
}
