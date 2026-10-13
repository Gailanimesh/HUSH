package com.silentzone.ui.dashboard

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.silentzone.SilentZoneApp
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.places.DeletedPlacesStore
import com.silentzone.data.places.DiscoveredPlace
import com.silentzone.ui.permission.PermissionHandler
import com.silentzone.ui.permission.PermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SilentZoneApp
    private val silenceZoneRepo = app.silenceZoneRepository
    private val travelAlarmRepo = app.travelAlarmRepository
    private val categoryRuleRepo = app.categoryRuleRepository
    private val smartCategoryManager = app.smartCategoryManager
    private val locationHelper = app.locationHelper

    // Theme Mode Preference
    private val prefs = getApplication<android.app.Application>().getSharedPreferences("hush_prefs", android.content.Context.MODE_PRIVATE)
    private val _themeMode = MutableStateFlow(
        try {
            com.silentzone.ui.theme.AppThemeMode.valueOf(
                prefs.getString("theme_mode", com.silentzone.ui.theme.AppThemeMode.SYSTEM.name) ?: com.silentzone.ui.theme.AppThemeMode.SYSTEM.name
            )
        } catch (e: Exception) {
            com.silentzone.ui.theme.AppThemeMode.SYSTEM
        }
    )
    val themeMode: StateFlow<com.silentzone.ui.theme.AppThemeMode> = _themeMode.asStateFlow()

    fun toggleThemeMode() {
        val next = when (_themeMode.value) {
            com.silentzone.ui.theme.AppThemeMode.DARK -> com.silentzone.ui.theme.AppThemeMode.LIGHT
            com.silentzone.ui.theme.AppThemeMode.LIGHT -> com.silentzone.ui.theme.AppThemeMode.SYSTEM
            com.silentzone.ui.theme.AppThemeMode.SYSTEM -> com.silentzone.ui.theme.AppThemeMode.DARK
        }
        _themeMode.value = next
        prefs.edit().putString("theme_mode", next.name).apply()
    }

    fun setThemeMode(mode: com.silentzone.ui.theme.AppThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString("theme_mode", mode.name).apply()
    }

    // Silence Zones: Exclusively user-created manual zones
    val silenceZones: StateFlow<List<SilenceZone>> = silenceZoneRepo.manualZones
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val travelAlarms: StateFlow<List<TravelAlarm>> = travelAlarmRepo.allAlarms
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categoryRules: StateFlow<List<CategoryRule>> = categoryRuleRepo.allRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Location stream: uses active FGS updates when running, or cached/fresh location when in standby
    private val _fallbackLocation = MutableStateFlow<Location?>(null)
    val userLocation: StateFlow<Location?> = kotlinx.coroutines.flow.combine(
        com.silentzone.location.RealtimeLocationService.currentLocation,
        _fallbackLocation
    ) { fgsLoc, fallbackLoc ->
        listOfNotNull(fgsLoc, fallbackLoc).maxByOrNull { it.elapsedRealtimeNanos }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isMonitoringActive: StateFlow<Boolean> = com.silentzone.location.RealtimeLocationService.isServiceRunning

    private val _discoveredPlaces = MutableStateFlow<List<DiscoveredPlace>>(emptyList())
    val discoveredPlaces: StateFlow<List<DiscoveredPlace>> = _discoveredPlaces.asStateFlow()

    private val _selectedCategories = MutableStateFlow<Set<String>>(
        setOf(
            CategoryRule.CATEGORY_WORSHIP,
            CategoryRule.CATEGORY_THEATER,
            CategoryRule.CATEGORY_OFFICE,
            CategoryRule.CATEGORY_CAFE,
            CategoryRule.CATEGORY_LIBRARY,
            CategoryRule.CATEGORY_COLLEGE,
            CategoryRule.CATEGORY_HEALTHCARE
        )
    )
    val selectedCategories: StateFlow<Set<String>> = _selectedCategories.asStateFlow()

    private var scanJob: kotlinx.coroutines.Job? = null

    private fun clearScan() {
        scanJob?.cancel()
        _discoveredPlaces.value = emptyList()
        _isScanningPlaces.value = false
        _scanStatusMessage.value = "Search again to apply the selected filters."
    }

    fun toggleCategoryFilter(categoryKey: String) {
        val current = _selectedCategories.value.toMutableSet()
        if (current.contains(categoryKey)) {
            if (current.size > 1) { // Keep at least one category selected
                current.remove(categoryKey)
            }
        } else {
            current.add(categoryKey)
        }
        clearScan()
        _selectedCategories.value = current
    }

    private val _searchRadius = MutableStateFlow(1500)
    val searchRadius: StateFlow<Int> = _searchRadius.asStateFlow()

    fun setSearchRadius(radius: Int) {
        clearScan()
        _searchRadius.value = radius.coerceIn(300, 5000)
    }

    private val _isScanningPlaces = MutableStateFlow(false)
    val isScanningPlaces: StateFlow<Boolean> = _isScanningPlaces.asStateFlow()

    private val _scanStatusMessage = MutableStateFlow("")
    val scanStatusMessage: StateFlow<String> = _scanStatusMessage.asStateFlow()

    private val _permissionStatus = MutableStateFlow(PermissionHandler.checkPermissions(application))
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    init {
        viewModelScope.launch {
            categoryRuleRepo.initializeDefaults()
            // Clean up any legacy auto-detected rows from silence_zones table
            silenceZoneRepo.purgeAutoDetectedZones()

            // Fetch initial location for foreground HUD if service is in standby
            launch {
                val loc = locationHelper.getCurrentLocation()
                if (loc != null) {
                    _fallbackLocation.value = loc
                }
            }

            // Auto-sync real-time monitoring service directly from Room database flows
            kotlinx.coroutines.flow.combine(
                silenceZoneRepo.manualZones,
                travelAlarmRepo.allAlarms,
                categoryRuleRepo.allRules
            ) { zones, alarms, rules ->
                Triple(
                    zones.count { it.isActive },
                    alarms.count { it.isArmed },
                    rules.count { it.isEnabled }
                )
            }.collect { (activeZonesCount, armedAlarmsCount, enabledRulesCount) ->
                com.silentzone.location.LocationMonitorController.syncMonitoringState(
                    getApplication(),
                    activeZonesCount,
                    armedAlarmsCount,
                    enabledRulesCount
                )
            }
        }
    }

    fun refreshCurrentLocation() {
        viewModelScope.launch {
            val loc = locationHelper.getCurrentLocation()
            if (loc != null) {
                _fallbackLocation.value = loc
            }
        }
    }

    fun refreshPermissions() {
        _permissionStatus.value = PermissionHandler.checkPermissions(getApplication())
        viewModelScope.launch {
            if (app.geofenceManager.hasRequiredPermissions()) {
                silenceZoneRepo.syncGeofences()
                travelAlarmRepo.syncGeofences()
            }
            com.silentzone.location.LocationMonitorController.syncMonitoringState(
                getApplication(), silenceZoneRepo.getActiveZones().size,
                travelAlarmRepo.getArmedAlarms().size
            )
        }
    }

    suspend fun getCurrentLocation(): Location? {
        return userLocation.value ?: locationHelper.getCurrentLocation()
    }

    fun addSilenceZone(
        name: String,
        latitude: Double,
        longitude: Double,
        radius: Float,
        dwellMinutes: Int,
        targetMode: Int = android.media.AudioManager.RINGER_MODE_VIBRATE
    ) {
        viewModelScope.launch {
            DeletedPlacesStore.unmarkPlaceDeleted(getApplication(), name, latitude, longitude)
            val zone = SilenceZone(
                name = name,
                latitude = latitude,
                longitude = longitude,
                radius = radius,
                dwellMinutes = dwellMinutes,
                isActive = true,
                targetMode = targetMode
            )
            silenceZoneRepo.insertZone(zone)
        }
    }

    fun toggleSilenceZoneActive(zone: SilenceZone) {
        viewModelScope.launch {
            silenceZoneRepo.toggleActive(zone)
        }
    }

    fun manualCancelSilence(zone: SilenceZone) {
        viewModelScope.launch {
            silenceZoneRepo.manualCancelSilence(zone)
        }
    }

    fun updateSilenceZone(zone: SilenceZone) {
        viewModelScope.launch {
            DeletedPlacesStore.unmarkPlaceDeleted(getApplication(), zone.name, zone.latitude, zone.longitude)
            silenceZoneRepo.updateZone(zone)
        }
    }

    fun deleteSilenceZone(zone: SilenceZone) {
        viewModelScope.launch {
            try {
                DeletedPlacesStore.markPlaceDeleted(getApplication(), zone.name, zone.latitude, zone.longitude)
                silenceZoneRepo.deleteZone(zone)
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", "Error deleting silence zone", e)
            }
        }
    }

    fun addTravelAlarm(
        name: String,
        latitude: Double,
        longitude: Double,
        radius: Float,
        vibrationOnly: Boolean = false,
        ringtoneUri: String? = null,
        ringtoneTitle: String? = "Default Alarm Tone"
    ) {
        viewModelScope.launch {
            val alarm = TravelAlarm(
                name = name,
                latitude = latitude,
                longitude = longitude,
                radius = radius,
                isArmed = true,
                hasTriggeredThisTrip = false,
                vibrationOnly = vibrationOnly,
                ringtoneUri = ringtoneUri,
                ringtoneTitle = ringtoneTitle ?: "Default Alarm Tone"
            )
            travelAlarmRepo.insertAlarm(alarm)
            com.silentzone.location.LocationMonitorController.startMonitoring(getApplication())
        }
    }

    fun updateTravelAlarm(alarm: TravelAlarm) {
        viewModelScope.launch {
            travelAlarmRepo.updateAlarm(alarm)
            if (alarm.isArmed) {
                com.silentzone.location.LocationMonitorController.startMonitoring(getApplication())
            }
        }
    }

    fun toggleTravelAlarmArmed(alarm: TravelAlarm) {
        viewModelScope.launch {
            travelAlarmRepo.toggleArmed(alarm)
            if (!alarm.isArmed) {
                com.silentzone.location.LocationMonitorController.startMonitoring(getApplication())
            }
        }
    }

    fun resetTravelAlarm(alarm: TravelAlarm) {
        viewModelScope.launch {
            travelAlarmRepo.resetAlarm(alarm)
            com.silentzone.location.LocationMonitorController.startMonitoring(getApplication())
        }
    }

    fun deleteTravelAlarm(alarm: TravelAlarm) {
        viewModelScope.launch {
            try {
                travelAlarmRepo.deleteAlarm(alarm)
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", "Error deleting travel alarm", e)
            }
        }
    }

    // --- Smart Category Methods ---

    fun toggleCategoryRuleEnabled(rule: CategoryRule) {
        viewModelScope.launch {
            val newEnabled = !rule.isEnabled
            categoryRuleRepo.setEnabled(rule.categoryKey, newEnabled)
            if (newEnabled) {
                com.silentzone.location.LocationMonitorController.startMonitoring(getApplication())

                // Instant Zero-Effort Background Discovery for Auto-Protect places tab
                launch {
                    _scanStatusMessage.value = "Scanning surrounding ${rule.displayName} places..."
                    val loc = userLocation.value ?: getCurrentLocation() ?: locationHelper.getCurrentLocation()
                    val lat = loc?.latitude ?: 12.9716
                    val lng = loc?.longitude ?: 77.5946
                    val places = smartCategoryManager.discoverPlaces(latitude = lat, longitude = lng, context = getApplication())
                    _discoveredPlaces.value = places
                    _scanStatusMessage.value = "Discovered surrounding ${rule.displayName} places."
                }
            }
        }
    }

    fun setCategoryRuleTargetMode(rule: CategoryRule, targetMode: Int) {
        viewModelScope.launch {
            categoryRuleRepo.setTargetMode(rule.categoryKey, targetMode)
        }
    }

    fun updateCategoryRuleSettings(rule: CategoryRule, radius: Float, dwellMinutes: Int) {
        viewModelScope.launch {
            val updated = rule.copy(defaultRadius = radius, defaultDwell = dwellMinutes)
            categoryRuleRepo.updateRule(updated)
        }
    }

    fun scanNearbyQuietPlaces(
        radiusMeters: Int = _searchRadius.value,
        categories: Set<String> = _selectedCategories.value
    ) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            if (categories.isEmpty()) {
                _scanStatusMessage.value = "Please select at least one category to search."
                return@launch
            }
            val searchRadius = radiusMeters.coerceIn(300, 5000)
            _isScanningPlaces.value = true
            _discoveredPlaces.value = emptyList()
            _scanStatusMessage.value = "Acquiring GPS location and scanning within ${searchRadius}m..."
            try {
                val candidate = locationHelper.getFreshHighAccuracyLocation(timeoutMs = 5000L)
                    ?: userLocation.value
                    ?: locationHelper.getCurrentLocation()
                val loc = candidate?.takeIf {
                    com.silentzone.location.ProximityPolicy.usableFix(it.hasAccuracy(), it.accuracy,
                        android.os.SystemClock.elapsedRealtime() - it.elapsedRealtimeNanos / 1_000_000L)
                }
                if (loc == null) {
                    _scanStatusMessage.value = "A fresh, accurate GPS location is needed. Enable precise location and try again."
                    return@launch
                }
                val places = smartCategoryManager.discoverPlaces(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    radiusMeters = searchRadius,
                    selectedCategories = categories,
                    context = getApplication()
                )
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _discoveredPlaces.value = places
                _scanStatusMessage.value = if (places.isEmpty()) {
                    "No places found within ${searchRadius}m. Try expanding the radius or changing categories."
                } else {
                    "Found ${places.size} places within ${searchRadius}m · GPS ±${loc.accuracy.toInt()}m. Tap a place to configure it."
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _scanStatusMessage.value = "Search failed. Check your connection and try again."
            } finally {
                // A cancelled older scan must not reset the replacement scan's loading state.
                if (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    _isScanningPlaces.value = false
                }
            }
        }
    }
}
