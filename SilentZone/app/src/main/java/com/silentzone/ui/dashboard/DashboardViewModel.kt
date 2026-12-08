package com.silentzone.ui.dashboard

import android.app.Application
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.silentzone.SilentZoneApp
import com.silentzone.alarm.AlarmVibrationService
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.places.DeletedPlacesStore
import com.silentzone.data.places.GeoPoint
import com.silentzone.data.places.Place
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.SmartCategoryManager
import com.silentzone.location.BackgroundHealth
import com.silentzone.location.LocationMonitorController
import com.silentzone.location.ProximityPolicy
import com.silentzone.location.RealtimeLocationService
import com.silentzone.location.TrackingCoordinator
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.permission.PermissionHandler
import com.silentzone.ui.permission.PermissionStatus
import com.silentzone.ui.permission.PhoneMakerSettings
import com.silentzone.ui.theme.AppThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the phone's sound is doing right now, for the hero panel. */
data class SoundState(
    val ringerMode: Int,
    val dndOn: Boolean,
    val quietZones: List<SilenceZone>
)

/** Everything the zone editor needs to open pre-filled. */
data class ZoneDraft(
    val id: Long = 0L,
    val name: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radius: Float = 150f,
    val dwellMinutes: Int = 0,
    val targetMode: Int = ZoneSoundMode.VIBRATE,
    val category: String? = null,
    val isActive: Boolean = true
) {
    companion object {
        fun from(zone: SilenceZone) = ZoneDraft(
            id = zone.id, name = zone.name, latitude = zone.latitude, longitude = zone.longitude,
            radius = zone.radius, dwellMinutes = zone.dwellMinutes,
            targetMode = ZoneSoundMode.normalize(zone.targetMode), category = zone.category,
            isActive = zone.isActive
        )
    }
}

data class AlarmDraft(
    val id: Long = 0L,
    val name: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radius: Float = 500f,
    val vibrationOnly: Boolean = false,
    val ringtoneUri: String? = null,
    val ringtoneTitle: String? = null
) {
    companion object {
        fun from(alarm: TravelAlarm) = AlarmDraft(
            id = alarm.id, name = alarm.name, latitude = alarm.latitude, longitude = alarm.longitude,
            radius = alarm.radius, vibrationOnly = alarm.vibrationOnly,
            ringtoneUri = alarm.ringtoneUri, ringtoneTitle = alarm.ringtoneTitle
        )
    }
}

/** A delete the snackbar can still undo. */
sealed interface UndoableDelete {
    val name: String

    data class Place(val zone: SilenceZone) : UndoableDelete {
        override val name: String get() = zone.name
    }

    data class Trip(val alarm: TravelAlarm) : UndoableDelete {
        override val name: String get() = alarm.name
    }
}

sealed interface ScanState {
    data object Idle : ScanState
    data class Partial(val done: Int, val total: Int) : ScanState
    data class Done(val count: Int, val radiusMeters: Int) : ScanState
    data class Failed(val reason: Reason) : ScanState {
        enum class Reason { NO_LOCATION, OFFLINE, UNAVAILABLE }
    }
}

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SilentZoneApp
    private val zoneRepo = app.silenceZoneRepository
    private val alarmRepo = app.travelAlarmRepository
    private val discovery = app.smartCategoryManager
    private val locationHelper = app.locationHelper
    private val prefs = application.getSharedPreferences("hush_prefs", Context.MODE_PRIVATE)

    // --- Theme ---------------------------------------------------------------------------

    private val _themeMode = MutableStateFlow(
        runCatching { AppThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "") }.getOrDefault(AppThemeMode.SYSTEM)
    )
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    fun cycleThemeMode() {
        val next = when (_themeMode.value) {
            AppThemeMode.SYSTEM -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.SYSTEM
        }
        _themeMode.value = next
        prefs.edit().putString(KEY_THEME, next.name).apply()
    }

    // --- Saved places and trips ------------------------------------------------------------

    // Each flag is set just before its list, so once both are true both lists are in.
    private val zonesLoaded = MutableStateFlow(false)
    private val alarmsLoaded = MutableStateFlow(false)

    val zones: StateFlow<List<SilenceZone>> = zoneRepo.manualZones
        .onEach { zonesLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val alarms: StateFlow<List<TravelAlarm>> = alarmRepo.allAlarms
        .onEach { alarmsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * True once both lists have come from the database. Before that Home would tell someone with
     * saved places that they have none, so the splash stays up instead (for at most [LOAD_WAIT_MS]).
     */
    val listsLoaded: StateFlow<Boolean> = combine(zonesLoaded, alarmsLoaded) { z, a -> z && a }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val ringingAlarmId: StateFlow<Long?> = AlarmVibrationService.ringing

    // --- Location ----------------------------------------------------------------------------

    private val _fallbackLocation = MutableStateFlow<Location?>(null)
    val userLocation: StateFlow<Location?> = combine(
        RealtimeLocationService.currentLocation, _fallbackLocation
    ) { live, fallback ->
        listOfNotNull(live, fallback).maxByOrNull { it.elapsedRealtimeNanos }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // --- Sound state -------------------------------------------------------------------------

    private val audioManager = application.getSystemService(AudioManager::class.java)
    private val notificationManager = application.getSystemService(NotificationManager::class.java)
    private val _ringer = MutableStateFlow(readRinger())

    private fun readRinger(): Pair<Int, Boolean> =
        audioManager.ringerMode to (notificationManager.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL)

    private val soundReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            _ringer.value = readRinger()
        }
    }

    val soundState: StateFlow<SoundState> = combine(_ringer, zones) { (mode, dnd), zoneList ->
        SoundState(mode, dnd, zoneList.filter { it.isActive && it.currentlySilenced })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SoundState(_ringer.value.first, _ringer.value.second, emptyList()))

    // --- Permissions -------------------------------------------------------------------------

    private val _permissions = MutableStateFlow(PermissionHandler.checkPermissions(application))
    val permissionStatus: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    /** Optional setup steps the user chose to skip ("Not now"). */
    private val _dismissedSteps = MutableStateFlow(prefs.getStringSet(KEY_DISMISSED_STEPS, emptySet()).orEmpty())
    val dismissedSteps: StateFlow<Set<String>> = _dismissedSteps.asStateFlow()

    /**
     * Permissions the user refused for good: Android no longer shows its prompt, so the setup
     * card explains the way through Settings instead of a button that does nothing.
     */
    private val _blockedSteps = MutableStateFlow(prefs.getStringSet(KEY_BLOCKED_STEPS, emptySet()).orEmpty())
    val blockedSteps: StateFlow<Set<String>> = _blockedSteps.asStateFlow()

    /** A tone the system picker returned, waiting for the alarm editor to take it. */
    data class PickedTone(val uri: String?, val title: String?)

    // Kept here, not in the Activity, so a pick survives rotation or a theme change while the
    // system picker is open.
    private val _pickedTone = MutableStateFlow<PickedTone?>(null)
    val pickedTone: StateFlow<PickedTone?> = _pickedTone.asStateFlow()

    fun onTonePicked(uri: String?, title: String?) {
        _pickedTone.value = PickedTone(uri, title)
    }

    fun consumePickedTone() {
        _pickedTone.value = null
    }

    fun markStepBlocked(step: com.silentzone.ui.permission.SetupStep) {
        val next = _blockedSteps.value + step.name
        if (next == _blockedSteps.value) return
        _blockedSteps.value = next
        prefs.edit().putStringSet(KEY_BLOCKED_STEPS, next).apply()
    }

    /** Forget refusals for steps that are no longer pending (granted in Settings). */
    private fun pruneBlockedSteps(status: PermissionStatus) {
        val pending = status.pendingSteps.map { it.name }.toSet()
        val next = _blockedSteps.value.filterTo(mutableSetOf()) { it in pending }
        if (next == _blockedSteps.value) return
        _blockedSteps.value = next
        prefs.edit().putStringSet(KEY_BLOCKED_STEPS, next).apply()
    }

    fun dismissStep(step: com.silentzone.ui.permission.SetupStep) {
        if (step.required) return
        val next = _dismissedSteps.value + step.name
        _dismissedSteps.value = next
        prefs.edit().putStringSet(KEY_DISMISSED_STEPS, next).apply()
    }

    // --- Nearby discovery --------------------------------------------------------------------

    private val _selectedCategories = MutableStateFlow(SmartCategoryManager.ALL_CATEGORIES)
    val selectedCategories: StateFlow<Set<String>> = _selectedCategories.asStateFlow()

    private val _searchRadius = MutableStateFlow(1000)
    val searchRadius: StateFlow<Int> = _searchRadius.asStateFlow()

    private val _places = MutableStateFlow<List<Place>>(emptyList())
    val discoveredPlaces: StateFlow<List<Place>> = _places.asStateFlow()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private var scanJob: Job? = null

    /** Opens the phone maker's background settings; the step then counts as done. */
    fun openPhoneMakerSettings(context: Context) {
        BackgroundHealth.markVendorStepDone(getApplication())
        PhoneMakerSettings.current()?.let { PhoneMakerSettings.open(context, it) }
            ?: PermissionHandler.openAppSettings(context)
        _permissions.value = PermissionHandler.checkPermissions(getApplication())
    }

    init {
        // Before anything restarts the tracker: if it should have been running but isn't, the
        // phone stopped it while Hush was closed. That re-opens the phone-maker step.
        if (BackgroundHealth.checkOnOpen(
                application,
                canRunInBackground = _permissions.value.canRunInBackground,
                trackerRunning = BackgroundHealth.isTrackerRunning(application),
                now = System.currentTimeMillis()
            )
        ) {
            android.util.Log.w("DashboardViewModel", "Background tracker had been stopped while Hush was closed")
            _permissions.value = PermissionHandler.checkPermissions(application)
        }

        ContextCompat.registerReceiver(
            application, soundReceiver,
            IntentFilter().apply {
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        viewModelScope.launch {
            app.categoryRuleRepository.initializeDefaults()
            zoneRepo.purgeAutoDetectedZones() // rows from the retired auto-enrol feature
        }
        viewModelScope.launch {
            locationHelper.getCurrentLocation()?.let { _fallbackLocation.value = it }
        }
        // Keep the realtime service in step with what is enabled.
        viewModelScope.launch {
            // Straight from Room, not the StateFlows: their empty placeholder would stop a healthy
            // tracker on every app open before the real lists load.
            combine(zoneRepo.manualZones, alarmRepo.allAlarms) { z, a -> z.count { it.isActive } to a.count { it.isArmed && !it.hasTriggeredThisTrip } }
                .distinctUntilChanged()
                .collect { (zoneCount, alarmCount) ->
                    LocationMonitorController.syncMonitoringState(getApplication(), zoneCount, alarmCount)
                }
        }
        // Background permission newly granted (or first launch with it): register geofences and
        // catch up on anything missed.
        viewModelScope.launch {
            permissionStatus.map { it.canRunInBackground }.distinctUntilChanged().collect { canRun ->
                if (canRun) TrackingCoordinator.reconcile(getApplication(), TrackingCoordinator.Reason.PERMISSION_CHANGED)
            }
        }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(soundReceiver) }
        super.onCleared()
    }

    /** Called from onResume: permissions and sound can change while we were away. */
    fun refresh() {
        _permissions.value = PermissionHandler.checkPermissions(getApplication())
        pruneBlockedSteps(_permissions.value)
        _ringer.value = readRinger()
        viewModelScope.launch { locationHelper.getCurrentLocation()?.let { _fallbackLocation.value = it } }
    }

    /**
     * "Use where I am now": a fix measured moments ago, never an old cached one (a stale fix would
     * save the place somewhere the user isn't).
     */
    suspend fun currentLocation(): Location? =
        freshLocationOrNull() ?: locationHelper.getFreshHighAccuracyLocation(timeoutMs = 8_000L)?.takeIf { it.isFresh(FRESH_FOR_SAVE_MS) }

    /** The live location if it is recent enough to pre-fill an editor, else null. */
    fun freshLocationOrNull(): Location? = userLocation.value?.takeIf { it.isFresh(FRESH_FOR_SAVE_MS) }

    private fun Location.isFresh(maxAgeMs: Long): Boolean =
        SystemClock.elapsedRealtime() - elapsedRealtimeNanos / 1_000_000L <= maxAgeMs

    // --- Zone actions ------------------------------------------------------------------------

    fun saveZone(draft: ZoneDraft) {
        val lat = draft.latitude ?: return
        val lng = draft.longitude ?: return
        viewModelScope.launch {
            DeletedPlacesStore.unmarkPlaceDeleted(getApplication(), draft.name, lat, lng)
            val zone = SilenceZone(
                id = draft.id,
                name = draft.name.trim(),
                latitude = lat,
                longitude = lng,
                radius = draft.radius.coerceIn(ProximityPolicy.MIN_RADIUS_METERS, 2000f),
                dwellMinutes = draft.dwellMinutes.coerceIn(0, 60),
                isActive = draft.isActive,
                targetMode = draft.targetMode,
                category = draft.category
            )
            if (draft.id == 0L) zoneRepo.insertZone(zone) else zoneRepo.updateZone(zone)
        }
    }

    fun setZoneActive(zone: SilenceZone, active: Boolean) {
        viewModelScope.launch { zoneRepo.setActive(zone, active) }
    }

    fun restoreSoundNow(zone: SilenceZone) {
        viewModelScope.launch { zoneRepo.manualCancelSilence(zone) }
    }

    fun deleteZone(zone: SilenceZone) {
        viewModelScope.launch {
            DeletedPlacesStore.markPlaceDeleted(getApplication(), zone.name, zone.latitude, zone.longitude)
            zoneRepo.deleteZone(zone)
        }
        _pendingUndo.value = UndoableDelete.Place(zone)
    }

    private fun undoDeleteZone(zone: SilenceZone) {
        viewModelScope.launch {
            DeletedPlacesStore.unmarkPlaceDeleted(getApplication(), zone.name, zone.latitude, zone.longitude)
            zoneRepo.insertZone(zone.copy(id = 0L, currentlySilenced = false))
        }
    }

    /** Pre-fills a new zone from a discovered place using that category's sensible defaults. */
    suspend fun draftFor(place: Place): ZoneDraft {
        val rule = discovery.defaultsFor(place.category)
        return ZoneDraft(
            name = place.name,
            latitude = place.latitude,
            longitude = place.longitude,
            radius = rule?.defaultRadius ?: 150f,
            dwellMinutes = rule?.defaultDwell ?: 0,
            targetMode = ZoneSoundMode.normalize(rule?.targetMode ?: ZoneSoundMode.VIBRATE),
            category = place.category
        )
    }

    // --- Alarm actions -----------------------------------------------------------------------

    fun saveAlarm(draft: AlarmDraft) {
        val lat = draft.latitude ?: return
        val lng = draft.longitude ?: return
        viewModelScope.launch {
            val alarm = TravelAlarm(
                id = draft.id,
                name = draft.name.trim(),
                latitude = lat,
                longitude = lng,
                radius = draft.radius.coerceIn(ProximityPolicy.MIN_RADIUS_METERS, 5000f),
                isArmed = true,
                hasTriggeredThisTrip = false,
                vibrationOnly = draft.vibrationOnly,
                ringtoneUri = draft.ringtoneUri,
                ringtoneTitle = draft.ringtoneTitle
            )
            if (draft.id == 0L) alarmRepo.insertAlarm(alarm) else alarmRepo.updateAlarm(alarm)
        }
    }

    fun setAlarmArmed(alarm: TravelAlarm, armed: Boolean) {
        viewModelScope.launch { alarmRepo.setArmed(alarm, armed) }
    }

    fun deleteAlarm(alarm: TravelAlarm) {
        viewModelScope.launch { alarmRepo.deleteAlarm(alarm) }
        _pendingUndo.value = UndoableDelete.Trip(alarm)
    }

    private fun undoDeleteAlarm(alarm: TravelAlarm) {
        viewModelScope.launch { alarmRepo.insertAlarm(alarm.copy(id = 0L, isArmed = false)) }
    }

    // --- Undo --------------------------------------------------------------------------------

    /** The latest delete, while its snackbar can still undo it. Held here so a rotation keeps it. */
    private val _pendingUndo = MutableStateFlow<UndoableDelete?>(null)
    val pendingUndo: StateFlow<UndoableDelete?> = _pendingUndo.asStateFlow()

    /** Undo was tapped: the place or trip comes back. */
    fun undoDelete(item: UndoableDelete) {
        settleDelete(item)
        when (item) {
            is UndoableDelete.Place -> undoDeleteZone(item.zone)
            is UndoableDelete.Trip -> undoDeleteAlarm(item.alarm)
        }
    }

    /** The snackbar went away without Undo: the delete stands. */
    fun settleDelete(item: UndoableDelete) {
        _pendingUndo.compareAndSet(item, null)
    }

    // --- Nearby ------------------------------------------------------------------------------

    fun toggleCategory(key: String) {
        val current = _selectedCategories.value
        _selectedCategories.value = when {
            key !in current -> current + key
            current.size > 1 -> current - key
            else -> current // keep at least one
        }
        invalidateScan()
    }

    fun setSearchRadius(meters: Int) {
        if (meters == _searchRadius.value) return
        _searchRadius.value = meters.coerceIn(300, 5000)
        invalidateScan()
    }

    private fun invalidateScan() {
        scanJob?.cancel()
        _places.value = emptyList()
        _scanState.value = ScanState.Idle
    }

    fun scanNearby() {
        scanJob?.cancel()
        val radius = _searchRadius.value
        val categories = _selectedCategories.value
        scanJob = viewModelScope.launch {
            _scanState.value = NearbyScan.startState(categories.size)
            _places.value = emptyList()
            try {
                val fix = NearbyScan.choose(
                    locationHelper.getFreshHighAccuracyLocation(timeoutMs = 6_000L)?.asCandidate(),
                    userLocation.value?.asCandidate()
                )
                if (fix == null) {
                    _scanState.value = ScanState.Failed(ScanState.Failed.Reason.NO_LOCATION)
                    return@launch
                }
                var done = 0
                app.placesRepository.nearby(GeoPoint(fix.latitude, fix.longitude), radius, categories)
                    .collect { found ->
                        done++
                        _places.value = found
                        _scanState.value = ScanState.Partial(done, categories.size)
                    }
                _scanState.value = ScanState.Done(_places.value.size, radius)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlacesException) {
                _scanState.value = ScanState.Failed(
                    if (e.kind == PlacesException.Kind.OFFLINE) ScanState.Failed.Reason.OFFLINE
                    else ScanState.Failed.Reason.UNAVAILABLE
                )
            } catch (e: Exception) {
                _scanState.value = ScanState.Failed(ScanState.Failed.Reason.UNAVAILABLE)
            }
        }
    }

    private fun Location.asCandidate() = NearbyScan.Candidate(
        this,
        if (hasAccuracy()) accuracy else null,
        SystemClock.elapsedRealtime() - elapsedRealtimeNanos / 1_000_000L
    )

    companion object {
        /** The longest the splash waits for the lists before Home shows anyway. */
        const val LOAD_WAIT_MS = 1_500L

        private const val KEY_THEME = "theme_mode"
        private const val KEY_DISMISSED_STEPS = "dismissed_setup_steps"
        private const val KEY_BLOCKED_STEPS = "blocked_setup_steps"
        private const val FRESH_FOR_SAVE_MS = 2 * 60_000L
        val CATEGORY_LABELS = linkedMapOf(
            CategoryRule.CATEGORY_WORSHIP to "Worship",
            CategoryRule.CATEGORY_THEATER to "Cinemas",
            CategoryRule.CATEGORY_LIBRARY to "Libraries",
            CategoryRule.CATEGORY_OFFICE to "Offices",
            CategoryRule.CATEGORY_COLLEGE to "Colleges",
            CategoryRule.CATEGORY_HEALTHCARE to "Hospitals",
            CategoryRule.CATEGORY_CAFE to "Cafés"
        )
    }
}
