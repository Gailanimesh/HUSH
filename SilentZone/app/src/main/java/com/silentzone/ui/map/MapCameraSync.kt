package com.silentzone.ui.map

import com.silentzone.data.places.GeoPoint
import kotlin.math.abs
import kotlin.math.cos

private const val POSITION_EPSILON = 1e-6
private const val ZOOM_EPSILON = 0.01

/** True when an external [camera] differs from where the map already is (so no fight with panning). */
internal fun shouldMoveCamera(currentLat: Double?, currentLon: Double?, camera: GeoPoint): Boolean =
    currentLat == null || currentLon == null ||
        abs(currentLat - camera.latitude) > POSITION_EPSILON ||
        abs(currentLon - camera.longitude) > POSITION_EPSILON

/** True when the zoom parameter differs from the map's current zoom. */
internal fun shouldApplyZoom(currentZoom: Double, zoomParam: Double): Boolean =
    abs(currentZoom - zoomParam) >= ZOOM_EPSILON

internal data class RadiusBounds(val north: Double, val south: Double, val east: Double, val west: Double)

/** The box around a radius circle, using the same degree spans as the drawn ring. */
internal fun radiusBounds(center: GeoPoint, radiusMeters: Float): RadiusBounds {
    val dLat = radiusMeters / METERS_PER_DEGREE
    val dLon = radiusMeters / (METERS_PER_DEGREE * cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01))
    return RadiusBounds(
        north = center.latitude + dLat,
        south = center.latitude - dLat,
        east = center.longitude + dLon,
        west = center.longitude - dLon
    )
}

private const val METERS_PER_DEGREE = 111_320.0
