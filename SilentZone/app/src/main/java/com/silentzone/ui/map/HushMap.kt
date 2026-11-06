package com.silentzone.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.silentzone.BuildConfig
import com.silentzone.data.places.GeoPoint
import com.silentzone.ui.theme.Hush
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.constants.MapLibreConstants
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.cos

private const val RADIUS_SOURCE = "hush-radius-src"
private const val RADIUS_FILL = "hush-radius-fill"
private const val RADIUS_LINE = "hush-radius-line"
// Point-label layers that can be tapped: OpenFreeMap Liberty, then Ola's default styles (light,
// dark and satellite share these ids). Ids missing from the loaded style are ignored by MapLibre.
private val POI_LAYERS = arrayOf(
    "poi_r1", "poi_r7", "poi_r20", "poi_transit",
    "poi", "poi_tbt", "poi_bus", "poi_railway", "poi_metro", "poi_monorail", "poi_airport"
)

/**
 * MapLibre vector map. [camera]/[zoom] move the map only when they differ from what the map last
 * reported through [onCameraIdle], so the user's own panning is never fought. The radius circle is
 * centred on the map centre. [darkOverrides] recolours the free light style for dark mode.
 * Each new [fitRequest] above 0 animates the camera so the whole radius circle fits with 48 dp
 * padding, centred on the map centre (or on the target of a camera move still under way).
 * A non-null [maxZoom] caps how far the user can zoom in (the camera is pulled down to it); null
 * lifts the cap. If the camera is still at the cap, it then redoes the last fit or zoom request the
 * cap stopped short, or else returns to the zoom the cap pulled the camera down from.
 */
@Composable
fun HushMap(
    styleUrl: String,
    fallbackStyleUrl: String,
    camera: GeoPoint,
    zoom: Double,
    radiusMeters: Float?,
    showUserLocation: Boolean,
    onCameraIdle: (GeoPoint) -> Unit,
    onPoiTap: (name: String, point: GeoPoint) -> Unit,
    modifier: Modifier = Modifier,
    darkOverrides: Boolean = false,
    fitRequest: Int = 0,
    maxZoom: Double? = null
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context)
        // Needs MapLibre initialised first (its HTTP classes read the application context), and
        // must precede MapView so tile/sprite/glyph requests carry the key. Idempotent.
        OlaMapAuth.install(BuildConfig.OLA_MAPS_API_KEY)
        MapView(context)
    }
    val fitPaddingPx = with(LocalDensity.current) { FIT_PADDING.roundToPx() }
    // Target of a camera move this map started that has not come to rest yet. A second animation
    // started in the same frame (zoom, fit) would otherwise cancel the move and stay where it began.
    val pendingMove = remember { PendingMove() }
    val zoomCap = remember { ZoomCap() }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleVersion by remember { mutableIntStateOf(0) }
    var usingFallback by remember { mutableStateOf(false) }

    val accent = Hush.colors.quiet.toArgb()
    val isDark = Hush.colors.isDark
    val latestAccent by rememberUpdatedState(accent)
    val latestDarkOverrides by rememberUpdatedState(darkOverrides)
    val latestDark by rememberUpdatedState(isDark)
    val latestFallback by rememberUpdatedState(fallbackStyleUrl)
    val latestIdle by rememberUpdatedState(onCameraIdle)
    val latestPoiTap by rememberUpdatedState(onPoiTap)
    val latestCamera by rememberUpdatedState(camera)
    val latestZoom by rememberUpdatedState(zoom)
    val latestRadius by rememberUpdatedState(radiusMeters)
    val latestMaxZoom by rememberUpdatedState(maxZoom)

    // Fits the radius circle, centred on the map centre (or on the target of a camera move still
    // under way). False when there is no circle to fit.
    fun fitRadius(m: MapLibreMap): Boolean {
        val radius = latestRadius?.takeIf { it > 0f } ?: return false
        val centre = pendingMove.target
            ?: m.cameraPosition.target?.let { GeoPoint(it.latitude, it.longitude) }
            ?: return false
        val b = radiusBounds(centre, radius)
        val bounds = LatLngBounds.Builder()
            .include(LatLng(b.north, b.east))
            .include(LatLng(b.south, b.west))
            .build()
        pendingMove.target = centre
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, fitPaddingPx))
        return true
    }

    // Lifecycle forwarding. `reached` tracks how far the MapView has been driven so a composable
    // leaving composition can unwind exactly the remaining steps (no leaked GL surface).
    DisposableEffect(lifecycle, mapView) {
        var reached = 0 // 1 created, 2 started, 3 resumed
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> if (reached == 0) { mapView.onCreate(null); reached = 1 }
                Lifecycle.Event.ON_START -> if (reached == 1) { mapView.onStart(); reached = 2 }
                Lifecycle.Event.ON_RESUME -> if (reached == 2) { mapView.onResume(); reached = 3 }
                Lifecycle.Event.ON_PAUSE -> if (reached == 3) { mapView.onPause(); reached = 2 }
                Lifecycle.Event.ON_STOP -> if (reached == 2) { mapView.onStop(); reached = 1 }
                Lifecycle.Event.ON_DESTROY -> if (reached == 1) { mapView.onDestroy(); reached = 0 }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (reached == 3) { mapView.onPause(); reached = 2 }
            if (reached == 2) { mapView.onStop(); reached = 1 }
            if (reached == 1) { mapView.onDestroy(); reached = 0 }
        }
    }

    // Map setup and listeners.
    DisposableEffect(mapView) {
        var disposed = false
        var mapRef: MapLibreMap? = null

        val failListener = MapView.OnDidFailLoadingMapListener {
            val m = mapRef
            if (m != null && !disposed && !usingFallback) {
                usingFallback = true // load the fallback once; never loops
                m.setStyle(latestFallback) { style ->
                    if (latestDark) applyDarkOverrides(style)
                    addRadiusLayers(style, latestAccent)
                    styleVersion++
                }
            }
        }
        val idleListener = MapLibreMap.OnCameraIdleListener {
            pendingMove.target = null
            val m = mapRef ?: return@OnCameraIdleListener
            val t = m.cameraPosition.target ?: return@OnCameraIdleListener
            val p = GeoPoint(t.latitude, t.longitude)
            latestIdle(p)
        }
        val moveListener = MapLibreMap.OnCameraMoveListener {
            val m = mapRef ?: return@OnCameraMoveListener
            val t = m.cameraPosition.target ?: return@OnCameraMoveListener
            val src = m.style?.getSourceAs<GeoJsonSource>(RADIUS_SOURCE) ?: return@OnCameraMoveListener
            src.setGeoJson(circleOf(GeoPoint(t.latitude, t.longitude), latestRadius))
        }
        val clickListener = MapLibreMap.OnMapClickListener { latLng ->
            val m = mapRef ?: return@OnMapClickListener false
            val hit = m.queryRenderedFeatures(m.projection.toScreenLocation(latLng), *POI_LAYERS)
                .firstNotNullOfOrNull { poiOf(it) }
            if (hit != null) {
                latestPoiTap(hit.first, hit.second)
                true
            } else {
                false
            }
        }

        mapView.addOnDidFailLoadingMapListener(failListener)
        mapView.getMapAsync { m ->
            if (disposed) return@getMapAsync
            mapRef = m
            m.uiSettings.isAttributionEnabled = true
            m.uiSettings.isLogoEnabled = true
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            val c = latestCamera
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(c.latitude, c.longitude), latestZoom))
            m.addOnCameraIdleListener(idleListener)
            m.addOnCameraMoveListener(moveListener)
            m.addOnMapClickListener(clickListener)
            map = m
        }
        onDispose {
            disposed = true
            mapView.removeOnDidFailLoadingMapListener(failListener)
            mapRef?.removeOnCameraIdleListener(idleListener)
            mapRef?.removeOnCameraMoveListener(moveListener)
            mapRef?.removeOnMapClickListener(clickListener)
            map = null
        }
    }

    // (Re)load the primary style when the URL or dark handling changes.
    LaunchedEffect(map, styleUrl, darkOverrides) {
        val m = map ?: return@LaunchedEffect
        usingFallback = false
        m.setStyle(styleUrl) { style ->
            if (latestDarkOverrides) applyDarkOverrides(style)
            addRadiusLayers(style, latestAccent)
            styleVersion++
        }
    }

    // External camera moves change the position only and keep the user's zoom.
    LaunchedEffect(map, camera) {
        val m = map ?: return@LaunchedEffect
        val t = m.cameraPosition.target
        if (!shouldMoveCamera(t?.latitude, t?.longitude, camera)) return@LaunchedEffect
        pendingMove.target = camera
        m.animateCamera(CameraUpdateFactory.newLatLng(LatLng(camera.latitude, camera.longitude)))
    }

    // The zoom parameter is applied only when it changes (or differs from the current zoom).
    LaunchedEffect(map, zoom) {
        val m = map ?: return@LaunchedEffect
        if (!shouldApplyZoom(m.cameraPosition.zoom, zoom)) return@LaunchedEffect
        val target = pendingMove.target
        m.animateCamera(
            if (target != null) {
                CameraUpdateFactory.newLatLngZoom(LatLng(target.latitude, target.longitude), zoom)
            } else {
                CameraUpdateFactory.zoomTo(zoom)
            }
        )
        // A cap stops this zoom short; it is applied in full when the cap lifts.
        if (latestMaxZoom != null) zoomCap.zoomRequested()
    }

    // Zoom cap. MapLibre clamps every camera update, the radius fit included, to the maximum set
    // here. Declared before the fit: a fit started in the same frame replaces the pull-down (MapLibre
    // clamps the fit anyway), so it also replaces the zoom to restore when the cap lifts.
    LaunchedEffect(map, maxZoom) {
        val m = map ?: return@LaunchedEffect
        val current = m.cameraPosition.zoom
        val target = pendingMove.target
        val animateTo = { z: Double ->
            m.animateCamera(
                if (target != null) {
                    CameraUpdateFactory.newLatLngZoom(LatLng(target.latitude, target.longitude), z)
                } else {
                    CameraUpdateFactory.zoomTo(z)
                }
            )
        }
        if (maxZoom != null) {
            m.setMaxZoomPreference(maxZoom)
            zoomCap.cappedAt = maxZoom
            val down = capZoomTarget(current, maxZoom)
            if (down != null) {
                zoomCap.pulledFrom = current
                animateTo(down)
            }
        } else {
            // MapLibre's own constant, not the maximum read back from the map: that reads back as
            // 25.500000000000004, which setMaxZoomPreference rejects as out of range, leaving the cap
            // in place (seen on device).
            m.setMaxZoomPreference(MapLibreConstants.MAXIMUM_ZOOM.toDouble())
            val action = liftAction(
                currentZoom = current,
                cappedAt = zoomCap.cappedAt,
                pulledFrom = zoomCap.pulledFrom,
                refitPending = zoomCap.refitPending,
                zoomPending = if (zoomCap.zoomPending) latestZoom else null
            )
            zoomCap.lifted()
            when (action) {
                is LiftAction.Restore -> animateTo(action.zoom)
                is LiftAction.ApplyZoom -> animateTo(action.zoom)
                LiftAction.Refit -> fitRadius(m)
                LiftAction.None -> Unit
            }
        }
    }

    // Fit the radius circle on request (declared after the camera effect so a move started in the
    // same frame is already recorded in pendingMove).
    LaunchedEffect(map, fitRequest) {
        val m = map ?: return@LaunchedEffect
        if (fitRequest <= 0) return@LaunchedEffect
        // A cap may stop the fit short; it is fitted again when the cap lifts.
        if (fitRadius(m) && latestMaxZoom != null) zoomCap.refitRequested()
    }

    // Radius circle, centred on the map centre (kept in sync while moving by moveListener).
    LaunchedEffect(styleVersion, radiusMeters, camera) {
        val m = map ?: return@LaunchedEffect
        val style = m.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect
        val t = m.cameraPosition.target ?: return@LaunchedEffect
        style.getSourceAs<GeoJsonSource>(RADIUS_SOURCE)
            ?.setGeoJson(circleOf(GeoPoint(t.latitude, t.longitude), radiusMeters))
    }

    // User location dot, only if a location permission is already granted (never requested here).
    LaunchedEffect(styleVersion, showUserLocation) {
        val m = map ?: return@LaunchedEffect
        val style = m.style ?: return@LaunchedEffect
        if (!style.isFullyLoaded) return@LaunchedEffect
        enableLocation(context, m, style, showUserLocation && hasLocationPermission(context))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private val FIT_PADDING = 48.dp

/** What a zoom cap needs to undo when it lifts (see [liftAction]). */
private class ZoomCap {
    var pulledFrom: Double? = null // zoom the cap pulled the camera down from
    var cappedAt: Double = 0.0 // the cap in force, or the last one
    var refitPending = false // a radius fit was made under the cap
    var zoomPending = false // the zoom parameter changed under the cap

    // A request made under the cap replaces whatever it pulled the camera down from.
    fun refitRequested() {
        pulledFrom = null
        refitPending = true
        zoomPending = false
    }

    fun zoomRequested() {
        pulledFrom = null
        zoomPending = true
        refitPending = false
    }

    fun lifted() {
        pulledFrom = null
        refitPending = false
        zoomPending = false
    }
}

private class PendingMove {
    var target: GeoPoint? = null
}

private fun poiOf(f: Feature): Pair<String, GeoPoint>? {
    val name = if (f.hasNonNullValueForProperty("name")) {
        runCatching { f.getStringProperty("name") }.getOrNull()
    } else {
        null
    }
    val point = f.geometry() as? Point
    return if (!name.isNullOrBlank() && point != null) {
        name to GeoPoint(point.latitude(), point.longitude())
    } else {
        null
    }
}

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission") // only called with enabled = true after hasLocationPermission
private fun enableLocation(context: Context, map: MapLibreMap, style: Style, enabled: Boolean) {
    val lc = map.locationComponent
    if (enabled) {
        lc.activateLocationComponent(LocationComponentActivationOptions.builder(context, style).build())
        lc.isLocationComponentEnabled = true
        lc.renderMode = RenderMode.NORMAL
    } else if (lc.isLocationComponentActivated) {
        lc.isLocationComponentEnabled = false
    }
}

private fun addRadiusLayers(style: Style, accent: Int) {
    if (style.getSource(RADIUS_SOURCE) != null) return
    style.addSource(GeoJsonSource(RADIUS_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
    style.addLayer(
        FillLayer(RADIUS_FILL, RADIUS_SOURCE).withProperties(fillColor(accent), fillOpacity(0.18f))
    )
    style.addLayer(
        LineLayer(RADIUS_LINE, RADIUS_SOURCE).withProperties(lineColor(accent), lineWidth(2f))
    )
}

private fun circleOf(center: GeoPoint, radiusMeters: Float?): FeatureCollection {
    if (radiusMeters == null || radiusMeters <= 0f) {
        return FeatureCollection.fromFeatures(emptyList<Feature>())
    }
    val dLat = radiusMeters / 111_320.0
    val dLon = radiusMeters / (111_320.0 * cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01))
    val ring = (0..64).map { i ->
        val a = Math.PI * 2 * (i % 64) / 64
        Point.fromLngLat(center.longitude + dLon * Math.cos(a), center.latitude + dLat * Math.sin(a))
    }
    return FeatureCollection.fromFeature(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))))
}
