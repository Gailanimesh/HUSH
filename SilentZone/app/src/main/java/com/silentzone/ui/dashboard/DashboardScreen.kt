package com.silentzone.ui.dashboard

import android.location.Location
import android.media.AudioManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Place
import com.silentzone.location.ProximityPolicy
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.components.EmptyMessage
import com.silentzone.ui.components.GroupedList
import com.silentzone.ui.components.RouteGlyph
import com.silentzone.ui.components.RowDivider
import com.silentzone.ui.components.SoundGlyph
import com.silentzone.ui.components.glyphModeFor
import com.silentzone.ui.map.LocationPicker
import android.os.Build
import com.silentzone.ui.permission.PermissionHandler
import com.silentzone.ui.permission.PermissionStatus
import com.silentzone.ui.permission.PhoneMakerSettings
import com.silentzone.ui.permission.Readiness
import com.silentzone.ui.permission.SetupStep
import com.silentzone.ui.theme.AppThemeMode
import com.silentzone.ui.theme.FigureStyle
import com.silentzone.ui.theme.Hush
import kotlinx.coroutines.launch

private enum class HomeTab(val label: String) { PLACES("Places"), TRIPS("Trips"), NEARBY("Nearby") }

private sealed interface Editor {
    data class Zone(val draft: ZoneDraft) : Editor
    data class Alarm(val draft: AlarmDraft) : Editor
}

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onRequestLocationPermissions: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onPickRingtone: (existingUri: String?, onPicked: (String?, String?) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val zones by viewModel.zones.collectAsStateWithLifecycle()
    val alarms by viewModel.alarms.collectAsStateWithLifecycle()
    val sound by viewModel.soundState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val dismissedSteps by viewModel.dismissedSteps.collectAsStateWithLifecycle()
    val blockedSteps by viewModel.blockedSteps.collectAsStateWithLifecycle()
    val location by viewModel.userLocation.collectAsStateWithLifecycle()
    val ringingId by viewModel.ringingAlarmId.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val categories by viewModel.selectedCategories.collectAsStateWithLifecycle()
    val searchRadius by viewModel.searchRadius.collectAsStateWithLifecycle()
    val places by viewModel.discoveredPlaces.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(HomeTab.PLACES) }
    var editor by remember { mutableStateOf<Editor?>(null) }
    var mapOpen by remember { mutableStateOf(false) }
    var previewPlace by remember { mutableStateOf<Place?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun newZone() {
        val here = viewModel.freshLocationOrNull()
        editor = Editor.Zone(ZoneDraft(latitude = here?.latitude, longitude = here?.longitude))
    }
    fun newTrip() { editor = Editor.Alarm(AlarmDraft()) }

    // Optional steps the user skipped come back while something they set up needs them.
    val neededNow = buildSet {
        if (alarms.any { it.isArmed && !it.hasTriggeredThisTrip }) add(SetupStep.FULL_SCREEN_ALERTS)
        if (zones.any { it.isActive && ZoneSoundMode.normalize(it.targetMode) != ZoneSoundMode.VIBRATE }) add(SetupStep.DND_ACCESS)
    }
    val visibleSteps = permissions.visibleSteps(dismissedSteps, neededNow)

    fun runStep(step: SetupStep) = if (step.name in blockedSteps) {
        // Android won't show its prompt again; only Settings can grant it now.
        PermissionHandler.openAppSettings(context)
    } else when (step) {
        SetupStep.LOCATION_SERVICES -> PermissionHandler.openLocationSettings(context)
        SetupStep.PRECISE_LOCATION -> onRequestLocationPermissions()
        SetupStep.BACKGROUND_LOCATION -> onRequestBackgroundLocation()
        SetupStep.NOTIFICATIONS -> onRequestNotificationPermission()
        SetupStep.FULL_SCREEN_ALERTS -> PermissionHandler.openFullScreenIntentSettings(context)
        SetupStep.DND_ACCESS -> PermissionHandler.openNotificationPolicySettings(context)
        SetupStep.BACKGROUND_RESTRICTED -> PermissionHandler.openAppSettings(context)
        SetupStep.BATTERY -> PermissionHandler.requestBatteryExemption(context)
        SetupStep.PHONE_MAKER -> viewModel.openPhoneMakerSettings(context)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            when (tab) {
                HomeTab.PLACES -> if (zones.isNotEmpty()) AddButton("New place", Hush.colors.quiet, Hush.colors.onQuiet, ::newZone)
                HomeTab.TRIPS -> if (alarms.isNotEmpty()) AddButton("New trip", Hush.colors.arrival, Hush.colors.onArrival, ::newTrip)
                HomeTab.NEARBY -> Unit
            }
        }
    ) { padding ->
        val listState = rememberLazyListState()
        val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }
        val scrimAlpha by animateFloatAsState(if (scrolled) 0.94f else 0f, label = "statusScrim")
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 96.dp)
        ) {
            item(key = "hero") {
                HeroPanel(
                    sound = sound,
                    activeZones = zones.count { it.isActive },
                    readiness = permissions.readiness,
                    trip = alarms.firstOrNull { it.isArmed && !it.hasTriggeredThisTrip },
                    ringingTrip = alarms.firstOrNull { it.id == ringingId },
                    location = location,
                    themeMode = themeMode,
                    onCycleTheme = viewModel::cycleThemeMode,
                    onRestoreSound = { sound.quietZones.forEach(viewModel::restoreSoundNow) },
                    onStopAlarm = { context.stopService(android.content.Intent(context, com.silentzone.alarm.AlarmVibrationService::class.java)) },
                    onOpenTrips = { tab = HomeTab.TRIPS }
                )
            }
            val step = visibleSteps.firstOrNull()
            if (step != null) {
                item(key = "setup") {
                    SetupCard(
                        step = step,
                        phoneMakerStopped = permissions.phoneMakerStoppedHush,
                        blocked = step.name in blockedSteps,
                        remaining = visibleSteps.size,
                        onAction = { runStep(step) },
                        onSkip = if (PermissionStatus.canSkip(step, neededNow)) ({ viewModel.dismissStep(step) }) else null
                    )
                }
            }
            item(key = "tabs") {
                SectionTabs(selected = tab, places = zones.size, trips = alarms.size, onSelect = { tab = it })
            }
            when (tab) {
                HomeTab.PLACES -> placesSection(
                    zones = zones,
                    location = location,
                    onOpen = { editor = Editor.Zone(ZoneDraft.from(it)) },
                    onToggle = viewModel::setZoneActive,
                    onRestore = viewModel::restoreSoundNow,
                    onAdd = ::newZone,
                    onBrowse = { tab = HomeTab.NEARBY },
                    cantWatch = permissions.readiness == Readiness.PAUSED
                )
                HomeTab.TRIPS -> tripsSection(
                    alarms = alarms,
                    location = location,
                    onOpen = { editor = Editor.Alarm(AlarmDraft.from(it)) },
                    onToggle = viewModel::setAlarmArmed,
                    onAdd = ::newTrip,
                    cantWatch = permissions.readiness == Readiness.PAUSED
                )
                HomeTab.NEARBY -> nearbySection(
                    selectedCategories = categories,
                    searchRadius = searchRadius,
                    places = places,
                    scanState = scanState,
                    onToggleCategory = viewModel::toggleCategory,
                    onRadius = viewModel::setSearchRadius,
                    onSearch = viewModel::scanNearby,
                    onOpenPlace = { place -> scope.launch { editor = Editor.Zone(viewModel.draftFor(place)) } },
                    onViewOnMap = { previewPlace = it }
                )
            }
        }
        // Keeps scrolled content legible under the transparent status bar.
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.background.copy(alpha = scrimAlpha))
        )
        }
    }

    // --- Editors --------------------------------------------------------------------------

    val current = editor
    if (current is Editor.Zone && !mapOpen) {
        ZoneEditorSheet(
            draft = current.draft,
            onDraftChange = { editor = Editor.Zone(it) },
            hasDndAccess = permissions.hasNotificationPolicyAccess || !permissions.dndAccessAvailable,
            onAllowDnd = { PermissionHandler.openNotificationPolicySettings(context) },
            onPickOnMap = { mapOpen = true },
            onUseMyLocation = viewModel::currentLocation,
            onSave = {
                viewModel.saveZone(current.draft)
                editor = null
                if (current.draft.id == 0L) tab = HomeTab.PLACES
            },
            onDelete = zones.firstOrNull { it.id == current.draft.id }?.let { zone ->
                {
                    editor = null
                    viewModel.deleteZone(zone)
                    scope.launch {
                        val result = snackbar.showSnackbar("${zone.name} deleted", "Undo", duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDeleteZone(zone)
                    }
                }
            },
            onDismiss = { editor = null }
        )
    }
    if (current is Editor.Alarm && !mapOpen) {
        AlarmEditorSheet(
            draft = current.draft,
            onDraftChange = { editor = Editor.Alarm(it) },
            userLocation = location,
            onPickOnMap = { mapOpen = true },
            onUseMyLocation = viewModel::currentLocation,
            onPickTone = {
                onPickRingtone(current.draft.ringtoneUri) { uri, title ->
                    (editor as? Editor.Alarm)?.let { editor = Editor.Alarm(it.draft.copy(ringtoneUri = uri, ringtoneTitle = title)) }
                }
            },
            onSave = {
                viewModel.saveAlarm(current.draft)
                editor = null
                tab = HomeTab.TRIPS
            },
            onDelete = alarms.firstOrNull { it.id == current.draft.id }?.let { alarm ->
                {
                    editor = null
                    viewModel.deleteAlarm(alarm)
                    scope.launch {
                        val result = snackbar.showSnackbar("${alarm.name} deleted", "Undo", duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDeleteAlarm(alarm)
                    }
                }
            },
            onDismiss = { editor = null }
        )
    }

    if (mapOpen && current != null) {
        val (lat, lng, radius, name) = when (current) {
            is Editor.Zone -> MapSeed(current.draft.latitude, current.draft.longitude, current.draft.radius, current.draft.name)
            is Editor.Alarm -> MapSeed(current.draft.latitude, current.draft.longitude, current.draft.radius, current.draft.name)
        }
        val isTrip = current is Editor.Alarm
        LocationPicker(
            initial = if (lat != null && lng != null) GeoPoint(lat, lng) else null,
            initialName = name,
            initialRadius = radius,
            radiusRange = if (isTrip) 200f..3000f else 100f..1000f,
            accent = if (isTrip) Hush.colors.arrival else Hush.colors.quiet,
            onCurrentLocation = viewModel::currentLocation,
            onDismiss = { mapOpen = false },
            onConfirm = { pickedName, pLat, pLng, pRadius ->
                editor = when (current) {
                    is Editor.Zone -> Editor.Zone(
                        current.draft.copy(
                            name = current.draft.name.ifBlank { pickedName },
                            latitude = pLat, longitude = pLng,
                            radius = pRadius.coerceIn(100f, 1000f)
                        )
                    )
                    is Editor.Alarm -> Editor.Alarm(
                        current.draft.copy(
                            name = current.draft.name.ifBlank { pickedName },
                            latitude = pLat, longitude = pLng,
                            radius = pRadius.coerceIn(200f, 3000f)
                        )
                    )
                }
                mapOpen = false
            }
        )
    }

    previewPlace?.let { place ->
        LocationPicker(
            initial = GeoPoint(place.latitude, place.longitude),
            initialName = place.name,
            initialRadius = 150f,
            radiusRange = 100f..1000f,
            accent = Hush.colors.quiet,
            onCurrentLocation = viewModel::currentLocation,
            onDismiss = { previewPlace = null },
            onConfirm = { pickedName, pLat, pLng, pRadius ->
                previewPlace = null
                scope.launch {
                    val base = viewModel.draftFor(place)
                    editor = Editor.Zone(
                        base.copy(
                            name = pickedName.ifBlank { place.name },
                            latitude = pLat, longitude = pLng,
                            radius = pRadius.coerceIn(100f, 1000f)
                        )
                    )
                }
            }
        )
    }
}

private data class MapSeed(val lat: Double?, val lng: Double?, val radius: Float, val name: String)

// --- Hero ---------------------------------------------------------------------------------

@Composable
private fun HeroPanel(
    sound: SoundState,
    activeZones: Int,
    readiness: Readiness,
    trip: TravelAlarm?,
    ringingTrip: TravelAlarm?,
    location: Location?,
    themeMode: AppThemeMode,
    onCycleTheme: () -> Unit,
    onRestoreSound: () -> Unit,
    onStopAlarm: () -> Unit,
    onOpenTrips: () -> Unit
) {
    val colors = Hush.colors
    val quiet = sound.quietZones.isNotEmpty()
    val background by animateColorAsState(
        if (quiet) colors.quietContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        label = "heroBackground"
    )
    val glyphColor = if (quiet) colors.quiet else MaterialTheme.colorScheme.onSurface

    val headline = when {
        quiet -> {
            val first = sound.quietZones.first().name
            val more = sound.quietZones.size - 1
            if (more > 0) "Quiet at $first and $more more" else "Quiet at $first"
        }
        sound.dndOn -> "Do Not Disturb is on"
        sound.ringerMode == AudioManager.RINGER_MODE_SILENT -> "Your phone is silent"
        sound.ringerMode == AudioManager.RINGER_MODE_VIBRATE -> "On vibrate"
        else -> "Ringer on"
    }
    val watching = activeZones > 0 || trip != null
    val detail = when {
        quiet -> "${ZoneSoundMode.getLabel(sound.quietZones.first().targetMode)} until you leave. Your earlier settings come back after."
        // Never promise what Hush can't do: say plainly when setup below blocks it.
        watching && readiness == Readiness.PAUSED ->
            "Paused. Hush can't watch your places or trips until you finish the step below."
        watching && readiness == Readiness.AT_RISK ->
            "Your phone may stop Hush in the background. Finish the step below so places and trips keep working."
        activeZones == 1 -> "Hush will quiet it at your saved place."
        activeZones > 1 -> "Hush will quiet it at $activeZones saved places."
        else -> "Save a place and Hush will quiet your phone whenever you're there."
    }

    Surface(
        color = background,
        shape = RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .statusBarsPadding()
                .padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Hush",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                IconButton(onClick = onCycleTheme) {
                    Icon(
                        when (themeMode) {
                            AppThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                            AppThemeMode.DARK -> Icons.Filled.DarkMode
                            AppThemeMode.LIGHT -> Icons.Filled.LightMode
                        },
                        contentDescription = "Appearance: ${themeMode.name.lowercase()}. Tap to change.",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            SoundGlyph(
                mode = glyphModeFor(sound.ringerMode, quiet || sound.dndOn),
                color = glyphColor,
                modifier = Modifier.size(width = 96.dp, height = 60.dp)
            )
            Spacer(Modifier.height(18.dp))
            Column(Modifier.padding(end = 12.dp)) {
                Text(
                    headline,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (quiet) {
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = onRestoreSound, shape = CircleShape) {
                        Text("Restore sound now", color = colors.quiet)
                    }
                }
                val shownTrip = ringingTrip ?: trip
                if (shownTrip != null) {
                    Spacer(Modifier.height(20.dp))
                    TripStrip(
                        trip = shownTrip,
                        ringing = ringingTrip != null,
                        location = location,
                        onStop = onStopAlarm,
                        onOpen = onOpenTrips
                    )
                }
            }
        }
    }
}

@Composable
private fun TripStrip(trip: TravelAlarm, ringing: Boolean, location: Location?, onStop: () -> Unit, onOpen: () -> Unit) {
    val colors = Hush.colors
    val distance = location?.let {
        val d = FloatArray(1)
        Location.distanceBetween(it.latitude, it.longitude, trip.latitude, trip.longitude, d)
        d[0]
    }
    Surface(
        color = colors.arrivalContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
    ) {
        Row(Modifier.padding(start = 6.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RouteGlyph(armed = true, arrived = ringing)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (ringing) "Arriving now" else "Wake-up alarm",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.arrival
                )
                Text(trip.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (ringing) {
                Button(
                    onClick = onStop,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.arrival, contentColor = colors.onArrival)
                ) { Text("Stop") }
            } else if (distance != null) {
                Text(
                    ProximityPolicy.formatDistance(distance),
                    style = FigureStyle.copy(fontSize = MaterialTheme.typography.displaySmall.fontSize),
                    color = colors.arrival
                )
            }
        }
    }
}

// --- Setup --------------------------------------------------------------------------------

private data class StepCopy(val title: String, val body: String, val action: String)

/**
 * Copy once the user has refused a permission for good: Android won't show its prompt again, so
 * say what stops working and exactly where in Settings to turn it back on.
 */
private fun blockedCopyFor(step: SetupStep): StepCopy? = when (step) {
    SetupStep.PRECISE_LOCATION -> StepCopy(
        "Location is off for Hush",
        "Without it Hush can't tell when you reach a place or a stop, and Android won't ask again. In Settings, open Permissions → Location, choose Allow all the time and turn on Use precise location.",
        "Open settings"
    )
    SetupStep.BACKGROUND_LOCATION -> StepCopy(
        "Location only while Hush is open",
        "So your places and trips stop working as soon as you close Hush. In Settings, open Permissions → Location and choose Allow all the time.",
        "Open settings"
    )
    SetupStep.NOTIFICATIONS -> StepCopy(
        "Notifications are off for Hush",
        "Trip alarms can't ring or show on your lock screen without them. In Settings, turn on notifications for Hush.",
        "Open settings"
    )
    else -> null
}

private fun copyFor(step: SetupStep, phoneMakerStopped: Boolean, blocked: Boolean): StepCopy =
    (if (blocked) blockedCopyFor(step) else null) ?: when (step) {
    SetupStep.LOCATION_SERVICES -> StepCopy("Turn on location", "Hush can't tell where you are while location is off.", "Open location settings")
    SetupStep.PRECISE_LOCATION -> StepCopy("Allow precise location", "Places can be as small as one building, so Hush needs your exact position.", "Allow")
    SetupStep.BACKGROUND_LOCATION -> StepCopy("Allow location all the time", "This keeps places and trips working while Hush is closed. On the next screen, choose \"Allow all the time\".", "Continue")
    SetupStep.NOTIFICATIONS -> StepCopy("Allow notifications", "Arrival alarms need them, and Hush uses them to tell you when your phone goes quiet.", "Allow")
    SetupStep.FULL_SCREEN_ALERTS -> StepCopy("Allow lock-screen alarms", "Lets an arrival alarm fill the screen while your phone is locked.", "Open settings")
    SetupStep.DND_ACCESS -> StepCopy("Allow Do Not Disturb access", "Needed for Silent and Do Not Disturb places. Without it, those places use vibrate.", "Open settings")
    SetupStep.BACKGROUND_RESTRICTED -> StepCopy("Battery use for Hush is Restricted", "Android won't run Hush while it's closed, so places and trips stop working. In App info, open Battery and choose Unrestricted.", "Open App info")
    SetupStep.BATTERY -> StepCopy("Keep Hush running in the background", "Otherwise Android pauses Hush to save battery, and places and trips only react once you open it. Hush uses GPS only near your places.", "Allow")
    SetupStep.PHONE_MAKER -> {
        val maker = PhoneMakerSettings.current()
        if (maker == null) {
            StepCopy("Let Hush run in the background", "Make sure your phone's battery settings don't close Hush.", "Open App info")
        } else {
            val guide = PhoneMakerSettings.guide(maker, PhoneMakerSettings.brandName(Build.MANUFACTURER, Build.BRAND), phoneMakerStopped)
            StepCopy(guide.title, guide.body, guide.action)
        }
    }
}

@Composable
private fun SetupCard(
    step: SetupStep,
    phoneMakerStopped: Boolean,
    blocked: Boolean,
    remaining: Int,
    onAction: () -> Unit,
    onSkip: (() -> Unit)?
) {
    val copy = copyFor(step, phoneMakerStopped, blocked)
    val accent = if (step.required) Hush.colors.alert else Hush.colors.quiet
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                if (remaining == 1) "One step left" else "$remaining steps left",
                style = MaterialTheme.typography.labelMedium,
                color = accent
            )
            Spacer(Modifier.height(6.dp))
            Text(copy.title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(copy.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface
                    )
                ) { Text(copy.action) }
                if (onSkip != null) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onSkip) { Text("Not now", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

// --- Tabs and lists -----------------------------------------------------------------------

@Composable
private fun SectionTabs(selected: HomeTab, places: Int, trips: Int, onSelect: (HomeTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        HomeTab.entries.forEach { t ->
            val isSelected = t == selected
            val count = when (t) {
                HomeTab.PLACES -> places
                HomeTab.TRIPS -> trips
                HomeTab.NEARBY -> 0
            }
            val accent = if (t == HomeTab.TRIPS) Hush.colors.arrival else Hush.colors.quiet
            val underline by animateDpAsState(if (isSelected) 20.dp else 0.dp, label = "tabUnderline")
            Column(
                Modifier
                    .clickable(role = Role.Tab) { onSelect(t) }
                    .semantics { this.selected = isSelected }
                    .padding(vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        t.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (count > 0) {
                        Spacer(Modifier.width(5.dp))
                        Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.height(3.dp).width(underline).background(accent, CircleShape))
            }
        }
    }
}

private fun LazyListScope.placesSection(
    zones: List<SilenceZone>,
    location: Location?,
    onOpen: (SilenceZone) -> Unit,
    onToggle: (SilenceZone, Boolean) -> Unit,
    onRestore: (SilenceZone) -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit,
    cantWatch: Boolean
) {
    if (zones.isEmpty()) {
        item(key = "places-empty") {
            EmptyMessage(
                title = "No quiet places yet",
                body = "Save the places where your phone should go quiet: a cinema, a place of worship, a library, the office."
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(
                        onClick = onAdd,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Hush.colors.quiet, contentColor = Hush.colors.onQuiet)
                    ) { Text("Add a place") }
                    TextButton(onClick = onBrowse) { Text("Find places near me", color = Hush.colors.quiet) }
                }
            }
        }
        return
    }
    itemsIndexed(zones, key = { _, z -> "zone-${z.id}" }) { index, zone ->
        Box(Modifier.padding(horizontal = 16.dp)) {
            GroupedList(shape = groupShape(index, zones.size)) {
                ZoneRow(
                    zone = zone,
                    userLocation = location,
                    onOpen = { onOpen(zone) },
                    onToggle = { onToggle(zone, it) },
                    onRestoreSound = { onRestore(zone) },
                    cantWatch = cantWatch
                )
                if (index < zones.lastIndex) RowDivider()
            }
        }
    }
}

private fun LazyListScope.tripsSection(
    alarms: List<TravelAlarm>,
    location: Location?,
    onOpen: (TravelAlarm) -> Unit,
    onToggle: (TravelAlarm, Boolean) -> Unit,
    onAdd: () -> Unit,
    cantWatch: Boolean
) {
    if (alarms.isEmpty()) {
        item(key = "trips-empty") {
            EmptyMessage(
                title = "No trips yet",
                body = "Set your stop before you doze off on the bus or train. Hush rings when you're close, even in silent mode."
            ) {
                Button(
                    onClick = onAdd,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Hush.colors.arrival, contentColor = Hush.colors.onArrival)
                ) { Text("Plan a trip") }
            }
        }
        return
    }
    item(key = "trips-note") {
        Text(
            "One trip can be on at a time. Turning one on turns the others off.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
        )
    }
    itemsIndexed(alarms, key = { _, a -> "trip-${a.id}" }) { index, alarm ->
        Box(Modifier.padding(horizontal = 16.dp)) {
            GroupedList(shape = groupShape(index, alarms.size)) {
                TripRow(
                    alarm = alarm,
                    userLocation = location,
                    onOpen = { onOpen(alarm) },
                    onToggle = { onToggle(alarm, it) },
                    cantWatch = cantWatch
                )
                if (index < alarms.lastIndex) RowDivider()
            }
        }
    }
}

@Composable
private fun AddButton(label: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(label) },
        shape = CircleShape,
        containerColor = container,
        contentColor = content
    )
}
