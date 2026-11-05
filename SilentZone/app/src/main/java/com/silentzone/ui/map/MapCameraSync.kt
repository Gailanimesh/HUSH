package com.silentzone.ui.map

import com.silentzone.data.places.GeoPoint
import kotlin.math.abs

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
