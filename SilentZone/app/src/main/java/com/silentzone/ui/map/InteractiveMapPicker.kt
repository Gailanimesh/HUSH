package com.silentzone.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.silentzone.data.places.DiscoveredPlace
import com.silentzone.data.places.DiscoveredPoiCandidate
import com.silentzone.data.places.PlaceDiscoveryService
import com.silentzone.ui.permission.PermissionHandler
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.TilesOverlay
import com.silentzone.ui.theme.Hush
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import org.osmdroid.views.overlay.infowindow.InfoWindow
import java.util.Locale


/**
 * Creates an authentic Google Maps red teardrop destination pin with sharp anchor tip,
 * inner circular white cutout, dark accent stroke, and soft ground shadow.
 */
private fun createDestinationPinDrawable(context: Context): Drawable {
    val density = context.resources.displayMetrics.density
    val width = (34 * density).toInt().coerceAtLeast(1)
    val height = (46 * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val cx = width / 2f
    val r = width * 0.38f
    val cy = r + (3f * density)
    val tipY = height - (4f * density)

    // 1. Soft Ground Drop Shadow
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(85, 0, 0, 0)
        style = Paint.Style.FILL
    }
    canvas.drawOval(
        cx - r * 0.75f, tipY - (2f * density),
        cx + r * 0.75f, tipY + (3.5f * density),
        shadowPaint
    )

    // 2. Google Maps Red Pin Teardrop Body with Smooth Tangents
    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#7B61E8") // Hush lilac
        style = Paint.Style.FILL
    }

    val pinPath = Path().apply {
        moveTo(cx, tipY)
        cubicTo(
            cx - (1.5f * density), tipY - (10f * density),
            cx - r, cy + (r * 0.65f),
            cx - r, cy
        )
        arcTo(
            cx - r, cy - r,
            cx + r, cy + r,
            180f, 180f, false
        )
        cubicTo(
            cx + r, cy + (r * 0.65f),
            cx + (1.5f * density), tipY - (10f * density),
            cx, tipY
        )
        close()
    }
    canvas.drawPath(pinPath, pinPaint)

    // 3. Darker Accent Border Stroke
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#4A33B0")
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }
    canvas.drawPath(pinPath, strokePaint)

    // 4. Pure White Inner Dot
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, r * 0.40f, dotPaint)

    return BitmapDrawable(context.resources, bitmap)
}

/**
 * Enables smooth horizontal sliding of the text cursor pointer backwards and forwards
 * through long text in search bars and text fields. When sliding left/backwards, the cursor
 * moves back towards index 0 and automatically scrolls the text field so the first letters
 * become visible and editable.
 */
fun Modifier.cursorScrubber(
    getTextFieldValue: () -> TextFieldValue,
    onTextFieldValueChange: (TextFieldValue) -> Unit,
    pxPerChar: Float = 14f
): Modifier = this.pointerInput(Unit) {
    var accumulatedDrag = 0f
    detectHorizontalDragGestures(
        onDragStart = { accumulatedDrag = 0f },
        onDragEnd = { accumulatedDrag = 0f },
        onDragCancel = { accumulatedDrag = 0f },
        onHorizontalDrag = { change, dragAmount ->
            accumulatedDrag += dragAmount
            val charDelta = (accumulatedDrag / pxPerChar).toInt()
            if (charDelta != 0) {
                accumulatedDrag -= charDelta * pxPerChar
                val current = getTextFieldValue()
                val currentPos = current.selection.start
                val newPos = (currentPos + charDelta).coerceIn(0, current.text.length)
                if (newPos != currentPos) {
                    change.consume()
                    onTextFieldValueChange(current.copy(selection = TextRange(newPos)))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InteractiveMapPickerDialog(
    initialLat: Double = 0.0,
    initialLng: Double = 0.0,
    initialRadius: Float = 150f,
    initialName: String = "",
    onFetchCurrentLocation: (suspend () -> Location?)? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, lat: Double, lng: Double, radius: Float) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isLocationTurnedOn by remember { mutableStateOf(PermissionHandler.isLocationEnabled(context)) }
    var showGpsDisabledDialog by remember { mutableStateOf(false) }

    val hasValidInitial = initialLat != 0.0 && initialLng != 0.0
    var currentLat by remember { mutableDoubleStateOf(if (hasValidInitial) initialLat else 12.9716) }
    var currentLng by remember { mutableDoubleStateOf(if (hasValidInitial) initialLng else 77.5946) }
    var currentRadius by remember { mutableFloatStateOf(initialRadius.coerceAtLeast(100f)) }
    var locationName by remember { mutableStateOf(initialName) }
    var locationNameValue by remember(initialName) {
        mutableStateOf(TextFieldValue(initialName, TextRange(initialName.length)))
    }
    LaunchedEffect(locationName) {
        if (locationName != locationNameValue.text) {
            locationNameValue = TextFieldValue(locationName, TextRange(locationName.length))
        }
    }

    var nearbyPoiCandidates by remember { mutableStateOf<List<DiscoveredPoiCandidate>>(emptyList()) }
    var selectedPoiCategory by remember { mutableStateOf<String?>(null) }
    var isEditingName by remember { mutableStateOf(false) }
    var isCardCollapsed by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchQueryValue by remember {
        mutableStateOf(TextFieldValue("", TextRange.Zero))
    }
    LaunchedEffect(searchQuery) {
        if (searchQuery != searchQueryValue.text) {
            searchQueryValue = TextFieldValue(searchQuery, TextRange(searchQuery.length))
        }
    }
    var isSearching by remember { mutableStateOf(false) }
    var isSearchExpanded by remember { mutableStateOf(false) }
    var isLocatingGps by remember { mutableStateOf(false) }
    var isResolvingPoi by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<DiscoveredPlace>>(emptyList()) }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var markerRef by remember { mutableStateOf<Marker?>(null) }
    var circleRef by remember { mutableStateOf<Polygon?>(null) }
    var mapOrientationDeg by remember { mutableFloatStateOf(0f) }

    val coroutineScope = rememberCoroutineScope()
    var lookupJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var hasAutoCentered by remember { mutableStateOf(hasValidInitial) }
    val discoveryService = remember { PlaceDiscoveryService() }

    fun resolveBuildingNameAt(lat: Double, lng: Double, snapToBuilding: Boolean = false) {
        lookupJob?.cancel()
        lookupJob = coroutineScope.launch {
            isResolvingPoi = true

            // 1. Check surrounding candidates for genuine registered venues/shops
            val candidates = discoveryService.lookupNearbyPoiCandidates(lat, lng, radiusMeters = 80, context = context)
            // A newer tap or drag moved the pin while this lookup ran: drop the stale answer.
            if (currentLat != lat || currentLng != lng) {
                isResolvingPoi = false
                return@launch
            }
            nearbyPoiCandidates = candidates

            if (candidates.isNotEmpty()) {
                val best = candidates.first()
                locationName = best.name
                selectedPoiCategory = best.category

                if (snapToBuilding) {
                    currentLat = best.latitude
                    currentLng = best.longitude
                    val snapPt = GeoPoint(best.latitude, best.longitude)
                    markerRef?.position = snapPt
                    circleRef?.points = Polygon.pointsAsCircle(snapPt, currentRadius.toDouble())
                    mapViewRef?.controller?.animateTo(snapPt)
                    mapViewRef?.invalidate()
                }
            } else {
                // 2. Fallback to exact reverse lookup
                val exact = discoveryService.resolveExactTappedBuilding(lat, lng, context)
                if (currentLat != lat || currentLng != lng) {
                    isResolvingPoi = false
                    return@launch
                }
                if (exact != null && exact.name.isNotBlank() && !exact.name.equals("Location", ignoreCase = true)) {
                    locationName = exact.name
                    selectedPoiCategory = exact.category
                } else {
                    locationName = ""
                    selectedPoiCategory = null
                }
            }
            isResolvingPoi = false
        }
    }

    fun updateMapTarget(lat: Double, lng: Double, radius: Float, animate: Boolean = true, resolvePoi: Boolean = false) {
        currentLat = lat
        currentLng = lng
        currentRadius = radius

        val pt = GeoPoint(lat, lng)
        markerRef?.position = pt
        circleRef?.points = Polygon.pointsAsCircle(pt, radius.toDouble())

        // Point directly to the location center without drifting
        if (animate) {
            mapViewRef?.controller?.animateTo(pt)
        } else {
            mapViewRef?.controller?.setCenter(pt)
        }
        mapViewRef?.invalidate()

        if (resolvePoi) {
            resolveBuildingNameAt(lat, lng, snapToBuilding = false)
        }
    }

    fun performSearch() {
        if (searchQuery.isNotBlank()) {
            lookupJob?.cancel()
            lookupJob = coroutineScope.launch {
                isSearching = true
                val results = discoveryService.searchPlaceByName(searchQuery, context)
                searchResults = results
                if (results.isNotEmpty()) {
                    val first = results.first()
                    locationName = first.name.split(",").firstOrNull() ?: first.name
                    updateMapTarget(first.latitude, first.longitude, currentRadius, animate = true, resolvePoi = false)
                }
                isSearching = false
            }
        }
    }

    fun centerOnGps() {
        val enabled = PermissionHandler.isLocationEnabled(context)
        isLocationTurnedOn = enabled
        if (!enabled) {
            showGpsDisabledDialog = true
            return
        }
        coroutineScope.launch {
            isLocatingGps = true
            val loc = onFetchCurrentLocation?.invoke()
            if (loc != null) {
                updateMapTarget(loc.latitude, loc.longitude, currentRadius, animate = true, resolvePoi = locationName.isBlank())
                mapViewRef?.controller?.setZoom(16.5)
            }
            isLocatingGps = false
        }
    }

    // Lifecycle check when resuming from Android Location Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mapViewRef?.onResume()
                val enabledNow = PermissionHandler.isLocationEnabled(context)
                isLocationTurnedOn = enabledNow
                if (enabledNow && !hasAutoCentered) {
                    hasAutoCentered = true
                    centerOnGps()
                }
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                mapViewRef?.onPause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapViewRef?.onDetach()
        }
    }

    // On initial mount: check GPS and center if coordinates are fresh
    LaunchedEffect(Unit) {
        val enabled = PermissionHandler.isLocationEnabled(context)
        isLocationTurnedOn = enabled
        if (!enabled) {
            showGpsDisabledDialog = true
        } else if (!hasAutoCentered) {
            hasAutoCentered = true
            centerOnGps()
        }
    }

    // GPS turned off alert dialog
    if (showGpsDisabledDialog) {
        AlertDialog(
            onDismissRequest = { showGpsDisabledDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.LocationOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = { Text("Turn On Device Location", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Device GPS / Location is turned OFF on your phone.\n\n" +
                    "To accurately detect your position and pick places nearby, please turn ON Location in Android Settings."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showGpsDisabledDialog = false
                        PermissionHandler.openLocationSettings(context)
                    }
                ) {
                    Icon(imageVector = Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Turn On Location")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGpsDisabledDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Map,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pick Location on Map", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    // 1. High-DPI Zero-Key MapView (Works reliably everywhere without API keys or billing)
                    val darkMap = Hush.colors.isDark
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            MapView(ctx).apply {
                                val mapView = this
                                // OpenStreetMap standard tiles. The app's User-Agent is set in
                                // SilentZoneApp as the OSM tile policy requires; attribution below.
                                setTileSource(TileSourceFactory.MAPNIK)
                                if (darkMap) {
                                    overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
                                }
                                overlays.add(CopyrightOverlay(ctx).apply {
                                    setTextColor(if (darkMap) AndroidColor.LTGRAY else AndroidColor.DKGRAY)
                                })

                                setMultiTouchControls(true)
                                isTilesScaledToDpi = true
                                setDestroyMode(false)
                                isHorizontalMapRepetitionEnabled = false
                                isVerticalMapRepetitionEnabled = false
                                setScrollableAreaLimitLatitude(85.0, -85.0, 0)
                                setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                                controller.setZoom(16.5)
                                val initialPt = GeoPoint(currentLat, currentLng)
                                controller.setCenter(initialPt)

                                // Draggable Destination Pin Marker with sharp tip anchor and NO popup bubble
                                val pinIcon = createDestinationPinDrawable(ctx)
                                val marker = Marker(this).apply {
                                    position = initialPt
                                    icon = pinIcon
                                    setAnchor(0.5f, 42f / 46f)
                                    title = null
                                    snippet = null
                                    infoWindow = null
                                    setOnMarkerClickListener { _, _ -> true }
                                    isDraggable = true
                                    setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                                        override fun onMarkerDrag(m: Marker?) {}
                                        override fun onMarkerDragStart(m: Marker?) {}
                                        override fun onMarkerDragEnd(m: Marker?) {
                                            m?.position?.let { pt ->
                                                InfoWindow.closeAllInfoWindowsOn(mapView)
                                                currentLat = pt.latitude
                                                currentLng = pt.longitude
                                                circleRef?.points = Polygon.pointsAsCircle(pt, currentRadius.toDouble())
                                                invalidate()
                                                resolveBuildingNameAt(pt.latitude, pt.longitude, snapToBuilding = true)
                                            }
                                        }
                                    })
                                }

                                // Translucent detection radius circle
                                val circle = Polygon(this).apply {
                                    points = Polygon.pointsAsCircle(initialPt, currentRadius.toDouble())
                                    fillPaint.color = AndroidColor.argb(45, 123, 97, 232)
                                    outlinePaint.color = AndroidColor.argb(230, 123, 97, 232)
                                    outlinePaint.strokeWidth = 3.5f
                                    infoWindow = null
                                    setOnClickListener { _, _, _ -> false }
                                }

                                // Fluid Two-Finger Map Rotation Gesture
                                val rotationOverlay = RotationGestureOverlay(this).apply {
                                    isEnabled = true
                                }
                                overlays.add(rotationOverlay)

                                // Track orientation for Compass FAB
                                addMapListener(object : org.osmdroid.events.MapListener {
                                    override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean {
                                        mapOrientationDeg = mapOrientation
                                        return false
                                    }
                                    override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean {
                                        mapOrientationDeg = mapOrientation
                                        return false
                                    }
                                })

                                // Map tap listener: checks for buildings/shops and auto-snaps to them
                                val tapOverlay = MapEventsOverlay(object : MapEventsReceiver {
                                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                                        p?.let { pt ->
                                            InfoWindow.closeAllInfoWindowsOn(mapView)
                                            currentLat = pt.latitude
                                            currentLng = pt.longitude
                                            marker.position = pt
                                            circle.points = Polygon.pointsAsCircle(pt, currentRadius.toDouble())
                                            invalidate()
                                            resolveBuildingNameAt(pt.latitude, pt.longitude, snapToBuilding = false)
                                        }
                                        return true
                                    }
                                    override fun longPressHelper(p: GeoPoint?): Boolean = false
                                })

                                overlays.add(tapOverlay)
                                overlays.add(circle)
                                overlays.add(marker)

                                mapViewRef = this
                                markerRef = marker
                                circleRef = circle

                                // Resolve initial surrounding building
                                resolveBuildingNameAt(currentLat, currentLng, snapToBuilding = false)
                            }
                        }
                    )

                    // 2. GPS Alert Banner (if location is disabled)
                    if (!isLocationTurnedOn) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 68.dp, top = 10.dp)
                                .align(Alignment.TopStart)
                                .clickable { showGpsDisabledDialog = true },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Location is OFF — tap to enable",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // 3. Floating Search Bar & Window
                    if (!isSearchExpanded) {
                        FloatingActionButton(
                            onClick = { isSearchExpanded = true },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 12.dp)
                                .size(44.dp),
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search Places",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .align(Alignment.TopCenter),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 6.dp,
                            shadowElevation = 6.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (searchQueryValue.text.length > 8 && searchQueryValue.selection.start > 0) {
                                        IconButton(
                                            onClick = {
                                                searchQueryValue = searchQueryValue.copy(selection = TextRange(0))
                                                searchQuery = searchQueryValue.text
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FirstPage,
                                                contentDescription = "Jump to beginning",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = "Search",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    BasicTextField(
                                        value = searchQueryValue,
                                        onValueChange = {
                                            searchQueryValue = it
                                            searchQuery = it.text
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(vertical = 12.dp)
                                            .cursorScrubber(
                                                getTextFieldValue = { searchQueryValue },
                                                onTextFieldValueChange = {
                                                    searchQueryValue = it
                                                    searchQuery = it.text
                                                }
                                            ),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.sp
                                        ),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        decorationBox = { innerTextField ->
                                            Box(contentAlignment = Alignment.CenterStart) {
                                                if (searchQueryValue.text.isEmpty()) {
                                                    Text(
                                                        text = "Search address, church, venue...",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontSize = 14.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                                    )
                                                }
                                                innerTextField()
                                            }
                                        }
                                    )
                                    if (isSearching) {
                                        CircularProgressIndicator(
                                            modifier = Modifier
                                                .padding(horizontal = 6.dp)
                                                .size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else if (searchQueryValue.text.isNotEmpty()) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clickable {
                                                        searchQueryValue = TextFieldValue("", TextRange.Zero)
                                                        searchQuery = ""
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Clear,
                                                    contentDescription = "Clear input",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .height(18.dp)
                                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clickable {
                                                    isSearchExpanded = false
                                                    searchResults = emptyList()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Close Search",
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }

                                if (searchResults.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    LazyColumn(modifier = Modifier.heightIn(max = 160.dp)) {
                                        items(searchResults) { item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        locationName = item.name.split(",").firstOrNull() ?: item.name
                                                        updateMapTarget(item.latitude, item.longitude, currentRadius, animate = true, resolvePoi = false)
                                                        searchResults = emptyList()
                                                        isSearchExpanded = false
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Place,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = item.name,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Floating Reset North Compass Button (Appears when map is rotated)
                    if (kotlin.math.abs(mapOrientationDeg) > 1f) {
                        FloatingActionButton(
                            onClick = {
                                mapViewRef?.setMapOrientation(0f, true)
                                mapOrientationDeg = 0f
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = if (!isSearchExpanded) 62.dp else 74.dp, end = 12.dp)
                                .size(40.dp),
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.error,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = "Reset North",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = -mapOrientationDeg }
                            )
                        }
                    }

                    // 4. Anchored Bottom Control Container (No Overlap with Map)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        // Floating "My GPS Location" FAB
                        FloatingActionButton(
                            onClick = { centerOnGps() },
                            modifier = Modifier
                                .padding(bottom = 10.dp, end = 4.dp)
                                .size(46.dp),
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
                        ) {
                            if (isLocatingGps) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = if (isLocationTurnedOn) Icons.Default.MyLocation else Icons.Default.LocationOff,
                                    contentDescription = "My GPS Location",
                                    tint = if (isLocationTurnedOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        // Bottom Sheet Hover Card
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(
                                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = if (isCardCollapsed) 6.dp else 12.dp,
                                        bottom = if (isCardCollapsed) 10.dp else 12.dp
                                    ),
                                verticalArrangement = Arrangement.spacedBy(if (isCardCollapsed) 4.dp else 10.dp)
                            ) {
                                // Top Drag Handle Bar
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 0.dp)
                                        .pointerInput(Unit) {
                                            detectVerticalDragGestures { _, dragAmount ->
                                                if (dragAmount > 8f) {
                                                    isCardCollapsed = true
                                                } else if (dragAmount < -8f) {
                                                    isCardCollapsed = false
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                isCardCollapsed = !isCardCollapsed
                                            }
                                            .padding(horizontal = 14.dp, vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(38.dp)
                                                .height(4.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                                    CircleShape
                                                )
                                        )
                                    }
                                }

                                if (isCardCollapsed) {
                                    // Collapsed compact row
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                isCardCollapsed = false
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.Place,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(38.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = if (locationName.isNotBlank()) locationName.trim() else "Selected Location",
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontSize = 14.5.sp,
                                                    lineHeight = 17.sp
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                softWrap = false
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "${currentRadius.toInt()}m radius • ${"%.3f, %.3f".format(Locale.US, currentLat, currentLng)}",
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontSize = 11.5.sp,
                                                    lineHeight = 14.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                softWrap = false
                                            )
                                        }

                                        Button(
                                            onClick = {
                                                val finalName = if (locationName.isNotBlank()) locationName.trim() else "Selected Location"
                                                onConfirm(finalName, currentLat, currentLng, currentRadius)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                            modifier = Modifier.height(38.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Confirm", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                } else {
                                    if (isEditingName) {
                                        // Dedicated full-width text editor with cursor scrubber and jump-to-first-letter
                                        OutlinedTextField(
                                            value = locationNameValue,
                                            onValueChange = {
                                                locationNameValue = it
                                                locationName = it.text
                                            },
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .cursorScrubber(
                                                    getTextFieldValue = { locationNameValue },
                                                    onTextFieldValueChange = {
                                                        locationNameValue = it
                                                        locationName = it.text
                                                    }
                                                ),
                                            shape = RoundedCornerShape(12.dp),
                                            leadingIcon = {
                                                if (locationNameValue.text.length > 8 && locationNameValue.selection.start > 0) {
                                                    IconButton(
                                                        onClick = {
                                                            locationNameValue = locationNameValue.copy(selection = TextRange(0))
                                                            locationName = locationNameValue.text
                                                        },
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.FirstPage,
                                                            contentDescription = "Jump to first letter",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Default.Place,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            },
                                            trailingIcon = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    if (locationNameValue.text.isNotEmpty()) {
                                                        IconButton(
                                                            onClick = {
                                                                locationNameValue = TextFieldValue("", TextRange.Zero)
                                                                locationName = ""
                                                            },
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Clear,
                                                                contentDescription = "Clear",
                                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                    IconButton(
                                                        onClick = { isEditingName = false },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = "Done",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        )
                                    } else {
                                        // Place Header Presentation when not editing
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (isResolvingPoi) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(20.dp),
                                                            strokeWidth = 2.5.dp,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Default.Place,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(24.dp)
                                                        )
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.width(12.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = locationName.ifBlank { "Selected Location" },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    softWrap = false
                                                )

                                                Text(
                                                    text = buildString {
                                                        if (!selectedPoiCategory.isNullOrBlank()) {
                                                            append(selectedPoiCategory)
                                                            append(" • ")
                                                        }
                                                        append("${"%.4f".format(Locale.US, currentLat)}, ${"%.4f".format(Locale.US, currentLng)}")
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    softWrap = false
                                                )
                                            }

                                            IconButton(onClick = { isEditingName = true }) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Edit Name",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Nearby POI Candidates Selector (when venues are detected near tap)
                                    if (nearbyPoiCandidates.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "Places detected near tap (tap to snap):",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 11.sp
                                            )
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                items(nearbyPoiCandidates) { candidate ->
                                                    val isSelected = locationName.equals(candidate.name, ignoreCase = true)
                                                    FilterChip(
                                                        selected = isSelected,
                                                        onClick = {
                                                            locationName = candidate.name
                                                            selectedPoiCategory = candidate.category
                                                            updateMapTarget(candidate.latitude, candidate.longitude, currentRadius, animate = true, resolvePoi = false)
                                                        },
                                                        label = {
                                                            Text(
                                                                text = "${candidate.name} (${candidate.distanceMeters}m)",
                                                                fontSize = 11.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Default.Place,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                                        ),
                                                        shape = RoundedCornerShape(10.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Detection Radius Header
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Detection Radius: ${currentRadius.toInt()}m",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = "${"%.4f".format(Locale.US, currentLat)}, ${"%.4f".format(Locale.US, currentLng)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    // Smooth Continuous Radius Slider
                                    Slider(
                                        value = currentRadius,
                                        onValueChange = { newRadius ->
                                            currentRadius = newRadius
                                            val pt = GeoPoint(currentLat, currentLng)
                                            circleRef?.points = Polygon.pointsAsCircle(pt, newRadius.toDouble())
                                            mapViewRef?.invalidate()
                                        },
                                        valueRange = 50f..1000f,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(26.dp)
                                    )

                                    // Quick Radius Preset Pills
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        listOf(50f to "50m", 100f to "100m", 150f to "150m", 300f to "300m", 500f to "500m").forEach { (rad, label) ->
                                            val isSelected = currentRadius.toInt() == rad.toInt()
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier.clickable {
                                                    currentRadius = rad
                                                    val pt = GeoPoint(currentLat, currentLng)
                                                    circleRef?.points = Polygon.pointsAsCircle(pt, rad.toDouble())
                                                    mapViewRef?.invalidate()
                                                }
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Full-Width Confirm Action Button
                                    Button(
                                        onClick = {
                                            val finalName = if (locationName.isNotBlank()) locationName.trim() else "Selected Location"
                                            onConfirm(finalName, currentLat, currentLng, currentRadius)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Confirm Location (${currentRadius.toInt()}m)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
