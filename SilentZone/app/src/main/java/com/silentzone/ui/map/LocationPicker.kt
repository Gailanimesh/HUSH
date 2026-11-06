package com.silentzone.ui.map

import android.location.Location
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Satellite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.silentzone.SilentZoneApp
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Suggestion
import com.silentzone.location.ProximityPolicy
import com.silentzone.ui.components.FieldLabel
import com.silentzone.ui.theme.FigureStyle
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.LocalHushColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PIN_SIZE = 44.dp

// Icons.Filled.Place draws its tip at y = 22 of a 24-unit box, so the tip sits this far above the
// icon's bottom edge.
private val PIN_TIP_INSET = PIN_SIZE * (2f / 24f)

/**
 * Full-screen place picker: the map moves under a fixed centre pin, with search suggestions as
 * you type, tap-a-business, and a radius slider. Returns the same (name, lat, lng, radius) the
 * editors already use. [name] is blank when nothing could be named, so the editor asks for one.
 */
@Composable
fun LocationPicker(
    initial: GeoPoint?,
    initialName: String,
    initialRadius: Float,
    radiusRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onCurrentLocation: suspend () -> Location?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, lat: Double, lng: Double, radius: Float) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        PickerContent(initial, initialName, initialRadius, radiusRange, accent, onCurrentLocation, onDismiss, onConfirm)
    }
}

@Composable
private fun PickerContent(
    initial: GeoPoint?,
    initialName: String,
    initialRadius: Float,
    radiusRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onCurrentLocation: suspend () -> Location?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, lat: Double, lng: Double, radius: Float) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { (context.applicationContext as SilentZoneApp).placesRepository }
    val state = remember { LocationPickerState(repo, scope, initial, initialName, initialRadius, radiusRange) }
    val focusManager = LocalFocusManager.current
    val dark = Hush.colors.isDark
    var satellite by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var locateFailed by remember { mutableStateOf(false) }
    val currentLocation by rememberUpdatedState(onCurrentLocation)

    DialogSystemBars(dark)

    suspend fun locate(): GeoPoint? {
        locating = true
        val found = try {
            currentLocation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        locating = false
        return found?.let { GeoPoint(it.latitude, it.longitude) }
    }

    // Opening without a saved point: try where the user is, once. If that fails the country view
    // stays and the user searches or moves the map.
    LaunchedEffect(Unit) {
        if (initial == null) {
            val here = locate()
            if (here != null && state.center == null) state.onMyLocation(here)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            SearchBar(
                query = state.query,
                onQueryChange = state::onQueryChange,
                onClose = onDismiss,
                onSearch = { focusManager.clearFocus() }
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // The radius ring takes the picker's accent (brass for trips, lilac for places).
                CompositionLocalProvider(LocalHushColors provides Hush.colors.copy(quiet = accent)) {
                    HushMap(
                        styleUrl = MapStyles.url(repo.usingOla, dark, satellite),
                        fallbackStyleUrl = MapStyles.freeFallback(dark),
                        camera = state.camera,
                        zoom = state.zoom,
                        radiusMeters = state.radius,
                        showUserLocation = true,
                        onCameraIdle = { point ->
                            val before = state.center
                            state.onCameraIdle(point)
                            // The user moved the pin themselves, so an old "couldn't get your
                            // location" note no longer applies.
                            if (state.center != before) locateFailed = false
                        },
                        onPoiTap = { name, point ->
                            focusManager.clearFocus()
                            locateFailed = false
                            state.onPoiTap(name, point)
                        },
                        modifier = Modifier.fillMaxSize(),
                        darkOverrides = !satellite && MapStyles.needsDarkOverrides(repo.usingOla, dark),
                        fitRequest = state.fitRequest,
                        maxZoom = if (satellite) MapStyles.SATELLITE_MAX_ZOOM else null
                    )
                }
                CentrePin(accent)

                if (satellite) {
                    // Sits at the top centre. A suggestion list, when shown, is drawn after it and
                    // so covers it; the attribution and logo are at the bottom start.
                    SatelliteNote(Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 16.dp, end = 16.dp))
                }

                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (MapStyles.satelliteAvailable(repo.usingOla)) {
                        MapButton(
                            icon = Icons.Filled.Satellite,
                            label = "Satellite view",
                            toggleState = if (satellite) "On" else "Off",
                            tint = if (satellite) accent else MaterialTheme.colorScheme.onSurface,
                            busy = false,
                            accent = accent,
                            onClick = { satellite = !satellite }
                        )
                    }
                    MapButton(
                        icon = Icons.Filled.MyLocation,
                        label = "Go to my location",
                        tint = MaterialTheme.colorScheme.onSurface,
                        busy = locating,
                        accent = accent,
                        onClick = {
                            scope.launch {
                                locateFailed = false
                                val here = locate()
                                if (here != null) state.onMyLocation(here) else locateFailed = true
                            }
                        }
                    )
                }

                if (state.suggestions.isNotEmpty()) {
                    SuggestionList(
                        suggestions = state.suggestions,
                        from = state.camera.takeIf { state.canConfirm },
                        onChoose = {
                            focusManager.clearFocus()
                            locateFailed = false
                            state.onSuggestionChosen(it)
                        },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
            PlaceCard(
                state = state,
                accent = accent,
                locateFailed = locateFailed,
                radiusRange = radiusRange,
                onConfirm = {
                    val c = state.center ?: return@PlaceCard
                    onConfirm(state.chosenName, c.latitude, c.longitude, state.radius)
                }
            )
        }
    }
}

@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit, onSearch: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search for a place", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                null
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            shape = MaterialTheme.shapes.small,
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Hush.colors.hairline),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<Suggestion>,
    from: GeoPoint?,
    onChoose: (Suggestion) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 6.dp,
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .heightIn(max = 320.dp)
    ) {
        LazyColumn(Modifier.padding(vertical = 6.dp)) {
            items(suggestions) { s ->
                SuggestionRow(s, from, onClick = { onChoose(s) })
                if (s !== suggestions.last()) {
                    HorizontalDivider(color = Hush.colors.hairline, modifier = Modifier.padding(start = 50.dp))
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(s: Suggestion, from: GeoPoint?, onClick: () -> Unit) {
    val distance = remember(s, from) {
        val lat = s.latitude
        val lng = s.longitude
        if (from == null || lat == null || lng == null) {
            null
        } else {
            val out = FloatArray(1)
            Location.distanceBetween(from.latitude, from.longitude, lat, lng, out)
            ProximityPolicy.formatDistance(out[0])
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Place, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                s.primary,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            s.secondary?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (distance != null) {
            Spacer(Modifier.width(12.dp))
            Text(distance, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The fixed pin: its tip sits exactly on the map centre, over a small shadow dot. */
@Composable
private fun BoxScope.CentrePin(accent: Color) {
    Box(
        Modifier
            .align(Alignment.Center)
            .size(width = 10.dp, height = 4.dp)
            .background(Color.Black.copy(alpha = 0.3f), CircleShape)
    )
    Icon(
        Icons.Filled.Place,
        contentDescription = null,
        tint = accent,
        modifier = Modifier
            .align(Alignment.Center)
            .offset(y = -(PIN_SIZE / 2) + PIN_TIP_INSET)
            .size(PIN_SIZE)
    )
}

/** Small rounded note, in the style of [MapButton], explaining the satellite zoom limit. */
@Composable
private fun SatelliteNote(modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 4.dp,
        modifier = modifier
    ) {
        Text(
            "Satellite photos only go this close.",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun MapButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    busy: Boolean,
    accent: Color,
    /** "On" or "Off" for a button that toggles something; read out after the label. */
    toggleState: String? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = !busy,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 4.dp,
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = label
                if (toggleState != null) stateDescription = toggleState
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun PlaceCard(
    state: LocationPickerState,
    accent: Color,
    locateFailed: Boolean,
    radiusRange: ClosedFloatingPointRange<Float>,
    onConfirm: () -> Unit
) {
    val center = state.center
    val title = when {
        center == null -> "Choose a place"
        state.chosenName.isNotEmpty() -> state.chosenName
        else -> "Unnamed spot"
    }
    val detail = when {
        center == null -> "Search, tap a name on the map, or move the map under the pin."
        state.lookup == PinLookup.Finding -> "Finding the place under the pin…"
        state.lookup == PinLookup.Failed -> "Couldn't look up this spot. You can still use it."
        else -> state.typeAndArea ?: formatCoordinates(center.latitude, center.longitude)
    }
    val onAccent = if (accent == Hush.colors.arrival) Hush.colors.onArrival else Hush.colors.onQuiet
    // Trips span kilometres, so their slider moves in 50 m steps; places in 10 m steps.
    val step = if (radiusRange.endInclusive - radiusRange.start > 1000f) 50f else 10f

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = if (center == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (locateFailed) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Couldn't get your location. Check that location is on, or move the map.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hush.colors.alert
                )
            }
            Spacer(Modifier.height(20.dp))

            FieldLabel("Radius") {
                Text(
                    ProximityPolicy.formatDistance(state.radius),
                    style = FigureStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                    color = accent
                )
            }
            Slider(
                value = state.radius,
                onValueChange = { state.onRadiusChange((it / step).roundToInt() * step) },
                valueRange = radiusRange,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = Hush.colors.raised,
                    activeTickColor = accent,
                    inactiveTickColor = Hush.colors.hairline
                ),
                modifier = Modifier.semantics {
                    contentDescription = "Radius"
                    stateDescription = ProximityPolicy.formatDistance(state.radius)
                }
            )
            Spacer(Modifier.height(16.dp))

            Button(
                onClick = onConfirm,
                enabled = state.canConfirm,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text("Use this place", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Status and navigation bar icons that suit the picker's theme (the dialog has its own window). */
@Composable
private fun DialogSystemBars(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        // The platform fits a dialog window between the bars unless told otherwise, which leaves
        // content laid out for the full height overflowing under the navigation bar. Make the window
        // itself full screen, with no scrim; the picker's surface fills it and its controls pad
        // themselves with the system-bar insets (not the keyboard, so the card stays behind it).
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setDimAmount(0f)
        if (Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply { setFitInsetsTypes(0) }
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
            )
        }
        // Android 15 draws the bars transparent itself; the setters are deprecated from then on.
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

// Same format as the editors' coordinates line; copied so ui.map does not depend on ui.dashboard.
private fun formatCoordinates(lat: Double, lng: Double): String {
    val ns = if (lat >= 0) "N" else "S"
    val ew = if (lng >= 0) "E" else "W"
    return String.format(Locale.US, "%.4f° %s, %.4f° %s", abs(lat), ns, abs(lng), ew)
}
