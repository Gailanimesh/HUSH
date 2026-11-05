package com.silentzone.data.places

data class GeoPoint(val latitude: Double, val longitude: Double)

data class Place(
    val id: String,
    val name: String,
    val category: String?,
    val typeLabel: String,
    val area: String?,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Int = 0
)

data class Suggestion(
    val id: String,
    val primary: String,
    val secondary: String?,
    val latitude: Double?,
    val longitude: Double?
)

class PlacesException(
    val kind: Kind,
    message: String? = null,
    cause: Throwable? = null
) : Exception(message, cause) {
    enum class Kind { OFFLINE, QUOTA, UNAVAILABLE }
}
