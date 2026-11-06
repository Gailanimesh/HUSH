package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.places.GeoPoint
import com.silentzone.ui.components.EmptyMessage
import com.silentzone.ui.components.GroupedList
import com.silentzone.ui.components.HushPrimaryButton
import com.silentzone.ui.components.RowDivider
import com.silentzone.ui.map.LocationPicker
import com.silentzone.ui.permission.PermissionHandler
import com.silentzone.ui.permission.SetupStep
import com.silentzone.ui.theme.ContentColumnPadding
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.LocalReduceMotion
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.MotionEasing
import com.silentzone.ui.theme.contentWidth
import com.silentzone.ui.theme.hushFadeThrough
import com.silentzone.ui.theme.hushTween
import com.silentzone.ui.theme.plus
import com.silentzone.ui.theme.settlingSize
import kotlinx.coroutines.launch

internal enum class HomeTab(val label: String) { PLACES("Places"), TRIPS("Trips"), NEARBY("Nearby") }

private const val HERO_KEY = "hero"
private const val SETUP_KEY = "setup"
private const val TABS_KEY = "tabs"

/** Room above the tabs in the list. The pinned copy leaves it out and sits right under the status bar. */
internal val TabsTopGap = 24.dp
internal val TabsBottomGap = 12.dp

/** Below this window height (landscape phones, split screen) the hero folds into a compact header. */
private val CompactHeroBelow = 480.dp

/** Room under the last row, so the floating button never covers it. */
private val FabClearance = 96.dp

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
    val loaded by viewModel.listsLoaded.collectAsStateWithLifecycle()
    val sound by viewModel.soundState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val dismissedSteps by viewModel.dismissedSteps.collectAsStateWithLifecycle()
    val location by viewModel.userLocation.collectAsStateWithLifecycle()
    val ringingId by viewModel.ringingAlarmId.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val categories by viewModel.selectedCategories.collectAsStateWithLifecycle()
    val searchRadius by viewModel.searchRadius.collectAsStateWithLifecycle()
    val places by viewModel.discoveredPlaces.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val pendingUndo by viewModel.pendingUndo.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(HomeTab.PLACES) }
    // The open editor with its unsaved draft, the map over it and a previewed place all survive
    // rotation, folding and resizing.
    var editor by rememberSaveable(stateSaver = EditorSaver) { mutableStateOf<Editor?>(null) }
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable(stateSaver = ZoneDraftSaver) { mutableStateOf<ZoneDraft?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var snackbarHeight by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val motion = rememberHomeMotion(tab, loaded)
    val crossfade = rememberThemeCrossfade()

    // safeDrawing without the keyboard: Home has no text field, and a sheet's keyboard mustn't move it.
    val safeBars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val step = permissions.pendingSteps.firstOrNull { it.required || it.name !in dismissedSteps }
    val tabsIndex = if (step != null) 2 else 1
    val currentTabsIndex by rememberUpdatedState(tabsIndex)
    val tabsPinned by remember(listState, density) {
        derivedStateOf {
            val pinAt = safeBars.getTop(density) - with(density) { TabsTopGap.roundToPx() }
            val tabs = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == TABS_KEY }
            shouldPinTabs(tabs?.offset, listState.firstVisibleItemIndex, currentTabsIndex, pinAt)
        }
    }
    val heroUnderBar by remember(listState, density) {
        derivedStateOf {
            val hero = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.key == HERO_KEY }
            hero != null && hero.offset + hero.size > safeBars.getTop(density)
        }
    }
    val quiet = sound.quietZones.isNotEmpty()
    val heroBackground = animateStateColor(
        if (quiet) Hush.colors.quietContainer else MaterialTheme.colorScheme.surfaceContainerLow
    )

    var fabExpanded by remember { mutableStateOf(true) }
    val fabTuck = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Scrolling down tucks the label away; scrolling back up brings it back.
                if (available.y < -1f) fabExpanded = false else if (available.y > 1f) fabExpanded = true
                return Offset.Zero
            }
        }
    }

    fun newZone() {
        val here = viewModel.freshLocationOrNull()
        editor = Editor.Zone(ZoneDraft(latitude = here?.latitude, longitude = here?.longitude))
    }
    fun newTrip() { editor = Editor.Alarm(AlarmDraft()) }

    fun selectTab(next: HomeTab) {
        if (next == tab) return
        val wasPinned = tabsPinned
        tab = next
        // Deep in a list, the new tab opens at its start, right under the pinned tabs.
        if (wasPinned) {
            scope.launch {
                listState.scrollToItem(tabsIndex)
                listState.scrollBy(with(density) { TabsTopGap.toPx() } - safeBars.getTop(density))
            }
        }
    }

    fun runStep(step: SetupStep) {
        when (step) {
            SetupStep.LOCATION_SERVICES -> PermissionHandler.openLocationSettings(context)
            SetupStep.PRECISE_LOCATION -> onRequestLocationPermissions()
            SetupStep.BACKGROUND_LOCATION -> onRequestBackgroundLocation()
            SetupStep.NOTIFICATIONS -> onRequestNotificationPermission()
            SetupStep.FULL_SCREEN_ALERTS -> PermissionHandler.openFullScreenIntentSettings(context)
            SetupStep.DND_ACCESS -> PermissionHandler.openNotificationPolicySettings(context)
            SetupStep.BATTERY -> PermissionHandler.openBatteryOptimizationSettings(context)
        }
    }

    // The delete it can undo is held by the view model, so after a rotation the snackbar comes back.
    LaunchedEffect(pendingUndo) {
        val item = pendingUndo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar("${item.name} deleted", "Undo", duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(item) else viewModel.settleDelete(item)
    }

    Box(Modifier.fillMaxSize().themeCrossfade(crossfade)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columnPadding = ContentColumnPadding(maxWidth, safeBars.only(WindowInsetsSides.Horizontal).asPaddingValues())
            val compactHero = maxHeight < CompactHeroBelow
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = safeBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                snackbarHost = {
                    SnackbarHost(snackbar, Modifier.contentWidth().onSizeChanged { snackbarHeight = it.height })
                },
                floatingActionButton = {
                    AddButton(
                        kind = when (tab) {
                            HomeTab.PLACES -> AddKind.PLACE.takeIf { zones.isNotEmpty() }
                            HomeTab.TRIPS -> AddKind.TRIP.takeIf { alarms.isNotEmpty() }
                            HomeTab.NEARBY -> null
                        },
                        expanded = fabExpanded || reduceMotion,
                        onAdd = { if (it == AddKind.TRIP) newTrip() else newZone() },
                        // Material's Scaffold leaves out the end inset; this also lines the button up
                        // with the content column on wide windows.
                        modifier = Modifier.padding(end = columnPadding.calculateEndPadding(LocalLayoutDirection.current))
                    )
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().nestedScroll(fabTuck)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = columnPadding + PaddingValues(
                            bottom = padding.calculateBottomPadding() + FabClearance + with(density) { snackbarHeight.toDp() }
                        )
                    ) {
                        item(key = HERO_KEY) {
                            HeroPanel(
                                sound = sound,
                                activeZones = zones.count { it.isActive },
                                trip = alarms.firstOrNull { it.isArmed && !it.hasTriggeredThisTrip },
                                ringingTrip = alarms.firstOrNull { it.id == ringingId },
                                location = location,
                                themeMode = themeMode,
                                background = heroBackground,
                                compact = compactHero,
                                columnPadding = columnPadding,
                                topInsets = safeBars,
                                motion = motion,
                                onCycleTheme = { crossfade.change(reduceMotion, viewModel::cycleThemeMode) },
                                onRestoreSound = { sound.quietZones.forEach(viewModel::restoreSoundNow) },
                                onStopAlarm = { context.stopService(android.content.Intent(context, com.silentzone.alarm.AlarmVibrationService::class.java)) },
                                onOpenTrips = { selectTab(HomeTab.TRIPS) }
                            )
                        }
                        if (step != null) {
                            item(key = SETUP_KEY) {
                                SetupCard(
                                    view = SetupView(step, remaining = permissions.pendingSteps.count { it.required || it.name !in dismissedSteps }),
                                    onAction = { runStep(it) },
                                    onSkip = viewModel::dismissStep,
                                    modifier = Modifier.homeItem(this, motion)
                                )
                            }
                        }
                        item(key = TABS_KEY) {
                            // While pinned, the copy in the bar is the one to read and tap; this one sits behind it.
                            val covered = if (tabsPinned) Modifier.clearAndSetSemantics { } else Modifier
                            Column(Modifier.homeItem(this, motion).then(covered)) {
                                Spacer(Modifier.height(TabsTopGap))
                                SectionTabs(selected = tab, places = zones.size, trips = alarms.size, onSelect = ::selectTab)
                                Spacer(Modifier.height(TabsBottomGap))
                            }
                        }
                        when (tab) {
                            HomeTab.PLACES -> placesSection(
                                zones = zones,
                                location = location,
                                motion = motion,
                                onOpen = { editor = Editor.Zone(ZoneDraft.from(it)) },
                                onToggle = viewModel::setZoneActive,
                                onRestore = viewModel::restoreSoundNow,
                                onAdd = ::newZone,
                                onBrowse = { selectTab(HomeTab.NEARBY) }
                            )
                            HomeTab.TRIPS -> tripsSection(
                                alarms = alarms,
                                location = location,
                                motion = motion,
                                onOpen = { editor = Editor.Alarm(AlarmDraft.from(it)) },
                                onToggle = viewModel::setAlarmArmed,
                                onAdd = ::newTrip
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
                                // The map starts from the same category defaults as tapping the row.
                                onViewOnMap = { place -> scope.launch { preview = viewModel.draftFor(place) } },
                                itemMotion = { Modifier.homeItem(this, motion, HomeTab.NEARBY) }
                            )
                        }
                    }
                    TopChrome(
                        listState = listState,
                        topInsets = safeBars,
                        columnPadding = columnPadding,
                        pinned = tabsPinned,
                        heroBackground = heroBackground,
                        overHero = heroUnderBar,
                        tab = tab,
                        places = zones.size,
                        trips = alarms.size,
                        onSelect = ::selectTab
                    )
                }
            }
        }
    }

    // --- Editors --------------------------------------------------------------------------

    val current = editor
    if (current is Editor.Zone && !mapOpen) {
        ZoneEditorSheet(
            draft = current.draft,
            onDraftChange = { editor = Editor.Zone(it) },
            hasDndAccess = permissions.hasNotificationPolicyAccess,
            // Low-RAM phones have no Do Not Disturb access screen; the sheet says so instead of offering one.
            onAllowDnd = if (permissions.dndAccessAvailable) {
                { PermissionHandler.openNotificationPolicySettings(context) }
            } else {
                null
            },
            onPickOnMap = { mapOpen = true },
            onUseMyLocation = viewModel::currentLocation,
            onSave = {
                viewModel.saveZone(current.draft)
                editor = null
                if (current.draft.id == 0L) selectTab(HomeTab.PLACES)
            },
            onDelete = zones.firstOrNull { it.id == current.draft.id }?.let { zone ->
                {
                    editor = null
                    viewModel.deleteZone(zone)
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
                selectTab(HomeTab.TRIPS)
            },
            onDelete = alarms.firstOrNull { it.id == current.draft.id }?.let { alarm ->
                {
                    editor = null
                    viewModel.deleteAlarm(alarm)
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

    preview?.let { draft ->
        val lat = draft.latitude
        val lng = draft.longitude
        if (lat != null && lng != null) {
            LocationPicker(
                initial = GeoPoint(lat, lng),
                initialName = draft.name,
                initialRadius = draft.radius,
                radiusRange = 100f..1000f,
                accent = Hush.colors.quiet,
                onCurrentLocation = viewModel::currentLocation,
                onDismiss = { preview = null },
                onConfirm = { pickedName, pLat, pLng, pRadius ->
                    preview = null
                    editor = Editor.Zone(
                        draft.copy(
                            name = pickedName.ifBlank { draft.name },
                            latitude = pLat, longitude = pLng,
                            radius = pRadius.coerceIn(100f, 1000f)
                        )
                    )
                }
            )
        }
    }
}

private data class MapSeed(val lat: Double?, val lng: Double?, val radius: Float, val name: String)

// --- Setup --------------------------------------------------------------------------------

private data class StepCopy(val title: String, val body: String, val action: String)

private fun copyFor(step: SetupStep) = when (step) {
    SetupStep.LOCATION_SERVICES -> StepCopy("Turn on location", "Hush can't tell where you are while location is off.", "Open location settings")
    SetupStep.PRECISE_LOCATION -> StepCopy("Allow precise location", "Places can be as small as one building, so Hush needs your exact position.", "Allow")
    SetupStep.BACKGROUND_LOCATION -> StepCopy("Allow location all the time", "This keeps places and trips working while Hush is closed. On the next screen, choose \"Allow all the time\".", "Continue")
    SetupStep.NOTIFICATIONS -> StepCopy("Allow notifications", "Arrival alarms need them, and Hush uses them to tell you when your phone goes quiet.", "Allow")
    SetupStep.FULL_SCREEN_ALERTS -> StepCopy("Allow lock-screen alarms", "Lets an arrival alarm fill the screen while your phone is locked.", "Open settings")
    SetupStep.DND_ACCESS -> StepCopy("Allow Do Not Disturb access", "Needed for Silent and Do Not Disturb places. Without it, those places use vibrate.", "Open settings")
    SetupStep.BATTERY -> StepCopy("Let Hush run in the background", "Some phones stop apps to save battery. Find Hush in the list and choose \"Don't optimise\".", "Open battery settings")
}

private data class SetupView(val step: SetupStep, val remaining: Int)

private val SetupRise = 6.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupCard(view: SetupView, onAction: (SetupStep) -> Unit, onSkip: (SetupStep) -> Unit, modifier: Modifier = Modifier) {
    val rise = with(LocalDensity.current) { SetupRise.roundToPx() }
    val fadeInSpec = hushTween<Float>(MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)
    val slideInSpec = hushTween<IntOffset>(MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)
    val fadeOutSpec = hushTween<Float>(MotionDuration.FadeThroughOut, MotionEasing.EmphasizedAccelerate)
    // A granted step gives way to the next like a light coming on: the old words fade, the new rise.
    val swap = ((fadeIn(fadeInSpec) + slideInVertically(slideInSpec) { rise }) togetherWith fadeOut(fadeOutSpec)).settlingSize()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)
    ) {
        AnimatedContent(view, transitionSpec = { swap }, contentKey = { it.step }, label = "setup") { shown ->
            val copy = copyFor(shown.step)
            val accent = if (shown.step.required) Hush.colors.alert else Hush.colors.quiet
            Column(Modifier.padding(20.dp)) {
                Text(
                    if (shown.remaining == 1) "One step left" else "${shown.remaining} steps left",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
                Spacer(Modifier.height(6.dp))
                Text(copy.title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(copy.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                // "Not now" moves under the button when both won't fit, instead of breaking mid-word.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HushPrimaryButton(
                        text = copy.action,
                        onClick = { onAction(shown.step) },
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface,
                        textStyle = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (!shown.step.required) {
                        TextButton(onClick = { onSkip(shown.step) }, modifier = Modifier.align(Alignment.CenterVertically)) {
                            Text("Not now", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

// --- Lists ----------------------------------------------------------------------------------

private fun LazyListScope.placesSection(
    zones: List<SilenceZone>,
    location: Location?,
    motion: HomeMotion,
    onOpen: (SilenceZone) -> Unit,
    onToggle: (SilenceZone, Boolean) -> Unit,
    onRestore: (SilenceZone) -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit
) {
    if (zones.isEmpty()) {
        item(key = "places-empty") {
            EmptyMessage(
                title = "No quiet places yet",
                body = "Save the places where your phone should go quiet: a cinema, a place of worship, a library, the office.",
                modifier = Modifier.homeItem(this, motion, HomeTab.PLACES)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HushPrimaryButton(
                        text = "Add a place",
                        onClick = onAdd,
                        containerColor = Hush.colors.quiet,
                        contentColor = Hush.colors.onQuiet
                    )
                    TextButton(onClick = onBrowse) { Text("Find places near me", color = Hush.colors.quiet) }
                }
            }
        }
        return
    }
    itemsIndexed(zones, key = { _, z -> "zone-${z.id}" }) { index, zone ->
        Box(Modifier.homeItem(this, motion, HomeTab.PLACES).padding(horizontal = 16.dp)) {
            GroupedList(shape = animatedGroupShape(index, zones.size)) {
                ZoneRow(
                    zone = zone,
                    userLocation = location,
                    onOpen = { onOpen(zone) },
                    onToggle = { onToggle(zone, it) },
                    onRestoreSound = { onRestore(zone) }
                )
                GroupDivider(visible = index < zones.lastIndex)
            }
        }
    }
}

private fun LazyListScope.tripsSection(
    alarms: List<TravelAlarm>,
    location: Location?,
    motion: HomeMotion,
    onOpen: (TravelAlarm) -> Unit,
    onToggle: (TravelAlarm, Boolean) -> Unit,
    onAdd: () -> Unit
) {
    if (alarms.isEmpty()) {
        item(key = "trips-empty") {
            EmptyMessage(
                title = "No trips yet",
                body = "Set your stop before you doze off on the bus or train. Hush rings when you're close, even in silent mode.",
                modifier = Modifier.homeItem(this, motion, HomeTab.TRIPS)
            ) {
                HushPrimaryButton(
                    text = "Plan a trip",
                    onClick = onAdd,
                    containerColor = Hush.colors.arrival,
                    contentColor = Hush.colors.onArrival
                )
            }
        }
        return
    }
    item(key = "trips-note") {
        Text(
            "One trip can be on at a time. Turning one on turns the others off.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.homeItem(this, motion, HomeTab.TRIPS).padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
        )
    }
    itemsIndexed(alarms, key = { _, a -> "trip-${a.id}" }) { index, alarm ->
        Box(Modifier.homeItem(this, motion, HomeTab.TRIPS).padding(horizontal = 16.dp)) {
            GroupedList(shape = animatedGroupShape(index, alarms.size)) {
                TripRow(
                    alarm = alarm,
                    userLocation = location,
                    onOpen = { onOpen(alarm) },
                    onToggle = { onToggle(alarm, it) }
                )
                GroupDivider(visible = index < alarms.lastIndex)
            }
        }
    }
}

private val GroupRadius = 24.dp

/**
 * [groupShape] whose corners ease when a row becomes the first or the last, so the group's rounded
 * ends follow a row that arrives or leaves instead of snapping before it has moved.
 */
@Composable
private fun animatedGroupShape(index: Int, count: Int): Shape {
    val spec = hushTween<Dp>(MotionDuration.Medium)
    val top by animateDpAsState(if (index == 0) GroupRadius else 0.dp, spec, label = "groupTop")
    val bottom by animateDpAsState(if (index == count - 1) GroupRadius else 0.dp, spec, label = "groupBottom")
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** The hairline under a grouped row. It fades rather than pops when the row becomes the last. */
@Composable
private fun GroupDivider(visible: Boolean) {
    val alpha = animateFloatAsState(if (visible) 1f else 0f, hushTween(MotionDuration.Quick), label = "divider")
    Box(Modifier.graphicsLayer { this.alpha = alpha.value }) { RowDivider() }
}

// --- Floating button ------------------------------------------------------------------------

private enum class AddKind(val label: String) { PLACE("New place"), TRIP("New trip") }

/**
 * Home's one floating button. It scales in once there is a list to add to, morphs between lilac
 * "New place" and brass "New trip" as the tab changes, and tucks its label away while scrolling down.
 */
@Composable
private fun AddButton(kind: AddKind?, expanded: Boolean, onAdd: (AddKind) -> Unit, modifier: Modifier = Modifier) {
    // While it scales away it keeps showing what it was.
    val shown = rememberLastNonNull(kind) ?: AddKind.PLACE
    val colors = Hush.colors
    val container by animateColorAsState(
        if (shown == AddKind.TRIP) colors.arrival else colors.quiet,
        hushTween(MotionDuration.Medium),
        label = "fabContainer"
    )
    val content by animateColorAsState(
        if (shown == AddKind.TRIP) colors.onArrival else colors.onQuiet,
        hushTween(MotionDuration.Medium),
        label = "fabContent"
    )
    val labelSwap = hushFadeThrough().settlingSize()
    AnimatedVisibility(
        visible = kind != null,
        modifier = modifier,
        enter = fadeIn(hushTween(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate)) +
            scaleIn(hushTween(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate), initialScale = 0.8f),
        exit = fadeOut(hushTween(MotionDuration.Quick, MotionEasing.EmphasizedAccelerate)) +
            scaleOut(hushTween(MotionDuration.Quick, MotionEasing.EmphasizedAccelerate), targetScale = 0.8f),
        label = "fab"
    ) {
        ExtendedFloatingActionButton(
            onClick = { onAdd(shown) },
            expanded = expanded,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = {
                AnimatedContent(shown.label, transitionSpec = { labelSwap }, label = "fabLabel") { Text(it) }
            },
            shape = CircleShape,
            containerColor = container,
            contentColor = content,
            // Still named when the label is tucked away.
            modifier = Modifier.semantics { contentDescription = shown.label }
        )
    }
}

private class LastValue<T : Any> {
    var value: T? = null
}

/** The latest non-null [value], so something animating away can keep showing what it showed. */
@Composable
private fun <T : Any> rememberLastNonNull(value: T?): T? {
    val last = remember { LastValue<T>() }
    if (value != null) last.value = value
    return last.value
}
