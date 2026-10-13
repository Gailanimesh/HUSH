package com.silentzone.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.silentzone.alarm.AlarmVibrationService
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.TravelAlarm
import com.silentzone.geofence.GeofenceManager
import com.silentzone.sound.SoundProfileManager
import com.silentzone.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * High-responsiveness foreground location service.
 *
 * Runs continuous high-accuracy fused location updates (every 2-3 seconds)
 * to bypass Android's 3-5 minute geofence throttling, enabling instant
 * quiet mode activation and instantaneous exit restoration without latency.
 */
class RealtimeLocationService : Service() {

    companion object {
        internal val transitionMutex = Mutex()

        private const val TAG = "RealtimeLocationService"
        const val ACTION_START_MONITORING = "com.silentzone.ACTION_START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.silentzone.ACTION_STOP_MONITORING"

        private const val UPDATE_INTERVAL_MS = 3000L
        private const val FASTEST_INTERVAL_MS = 2000L
        private const val HYSTERESIS_BUFFER_METERS = 6f
        private const val AUTO_PROTECT_ZONE_ID = -9999L

        // Live location exposed to UI and ViewModels
        private val _currentLocation = MutableStateFlow<Location?>(null)
        val currentLocation: StateFlow<Location?> = _currentLocation.asStateFlow()

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var db: SilentZoneDatabase
    private lateinit var soundManager: SoundProfileManager
    private lateinit var notifier: TravelAlarmNotifier
    private lateinit var geofenceManager: GeofenceManager
    private lateinit var smartCategoryManager: com.silentzone.data.places.SmartCategoryManager

    private var activeAutoPlace: com.silentzone.data.places.DiscoveredPlace? = null
    private var activeAutoRule: com.silentzone.data.model.CategoryRule? = null
    private var activeAutoPriorMode: Int? = null

    // Prevents concurrent duplicate alarm dispatches while Room DB update completes
    private val triggeringAlarmIds = ConcurrentHashMap.newKeySet<Long>()

    // Tracks when the user first entered a zone for dwell time calculation
    private val zoneDwellStartTime = ConcurrentHashMap<Long, Long>()

    // Debounce maps: require confirmed consecutive readings to prevent fluctuations and flapping
    private val exitConfirmationCounts = ConcurrentHashMap<Long, Int>()
    private val entryConfirmationCounts = ConcurrentHashMap<Long, Int>()

    private var lastFilteredLocation: Location? = null
    private var lastLocationTimeMs: Long = 0L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val lastLoc = result.lastLocation ?: return
            serviceScope.launch {
                transitionMutex.withLock {
                    evaluateProximity(lastLoc)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifier = TravelAlarmNotifier(this)
        // 1. MUST start foreground notification immediately to satisfy Android 8+ foreground service requirements
        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start foreground notification in onCreate", e)
            stopSelf()
            return
        }

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        db = SilentZoneDatabase.getDatabase(this)
        soundManager = SoundProfileManager(this)
        geofenceManager = GeofenceManager(this)

        val app = application as? com.silentzone.SilentZoneApp
        smartCategoryManager = app?.smartCategoryManager ?: com.silentzone.data.places.SmartCategoryManager(
            com.silentzone.data.repository.CategoryRuleRepository(db.categoryRuleDao()),
            com.silentzone.data.repository.SilenceZoneRepository(db.silenceZoneDao(), geofenceManager, soundManager),
            com.silentzone.data.places.PlaceDiscoveryService()
        )

        startLocationUpdates()
        Log.d(TAG, "RealtimeLocationService started.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MONITORING) {
            Log.d(TAG, "Stop action received. Stopping RealtimeLocationService.")
            stopSelf()
            return START_NOT_STICKY
        }

        // CRITICAL: Every startForegroundService invocation must be paired with startForeground
        // to prevent ForegroundServiceDidNotStartInTimeException / RemoteServiceException crash
        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to refresh foreground notification in onStartCommand", e)
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            WatchdogReceiver.scheduleHeartbeat(this)
        } catch (e: Exception) {
            Log.w(TAG, "Could not schedule watchdog heartbeat in onStartCommand: ${e.message}")
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, TravelAlarmNotifier.CHANNEL_REALTIME_MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
            .setContentTitle("Hush Location Monitoring")
            .setContentText("Monitoring active silence zones and travel alarms")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle("Hush • Location Monitoring Active")
                    .bigText("Location monitoring is running for your enabled silence zones and armed arrival alarms.")
                    .setSummaryText("Zones & Arrival Alarms")
            )
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                TravelAlarmNotifier.NOTIF_ID_REALTIME_MONITOR,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
            )
        } else {
            startForeground(TravelAlarmNotifier.NOTIF_ID_REALTIME_MONITOR, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            Log.w(TAG, "Cannot start location updates without location permission.")
            stopSelf()
            return
        }

        // 1. Continuous high-accuracy fused location updates (every 2s) with accurate location gating
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(FASTEST_INTERVAL_MS)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(false)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback,
                Looper.getMainLooper()
            ).addOnSuccessListener {
                _isServiceRunning.value = true
            }.addOnFailureListener { error ->
                Log.e(TAG, "Location subscription failed", error)
                _isServiceRunning.value = false
                stopSelf()
            }
            Log.d(TAG, "Fused location tracking active (interval=${UPDATE_INTERVAL_MS}ms).")
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException requesting fused location updates", e)
            stopSelf()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to request fused location updates: ${e.message}")
            stopSelf()
        }
    }

    /**
     * Evaluates real-time geodetic distance to all active silence zones and armed travel alarms.
     * Features instant sub-second entry/exit response with debounced filtering to eliminate fluctuations.
     */
    private suspend fun evaluateProximity(location: Location) {
        val now = SystemClock.elapsedRealtime()
        val fixTime = location.elapsedRealtimeNanos / 1_000_000L
        if (!ProximityPolicy.usableFix(location.hasAccuracy(), location.accuracy, now - fixTime)) {
            entryConfirmationCounts.clear()
            exitConfirmationCounts.clear()
            zoneDwellStartTime.clear()
            return
        }
        if (fixTime <= lastLocationTimeMs) return
        if (fixTime - lastLocationTimeMs > ProximityPolicy.MAX_FIX_AGE_MS) {
            entryConfirmationCounts.clear()
            exitConfirmationCounts.clear()
            zoneDwellStartTime.clear()
        }

        // Speed/teleport check: reject impossible multipath satellite spikes (> 45 m/s = 162 km/h)
        val prev = lastFilteredLocation
        if (prev != null) {
            val dtSec = (fixTime - lastLocationTimeMs) / 1000f
            if (dtSec in 0.5f..30f) {
                val stepDist = FloatArray(1)
                Location.distanceBetween(prev.latitude, prev.longitude, location.latitude, location.longitude, stepDist)
                val speed = stepDist[0] / dtSec
                if (speed > 45f) {
                    Log.w(TAG, "Rejecting GPS teleport spike: speed=${speed.toInt()} m/s")
                    return
                }
            }
        }
        lastFilteredLocation = location
        lastLocationTimeMs = fixTime
        _currentLocation.value = location

        val activeZones = db.silenceZoneDao().getActiveZones()
        val activeIds = activeZones.map { it.id }.toSet()
        zoneDwellStartTime.keys.retainAll(activeIds)
        entryConfirmationCounts.keys.retainAll(activeIds)
        exitConfirmationCounts.keys.retainAll(activeIds + AUTO_PROTECT_ZONE_ID)
        val armedAlarms = db.travelAlarmDao().getArmedAlarms()

        // Stop tracking only when all saved monitoring tasks are disabled.
        if (!ProximityPolicy.needsTracking(activeZones.size, armedAlarms.size) && activeAutoPlace == null) {
            Log.d(TAG, "No active zones or alarms. Stopping location tracking.")
            stopSelf()
            return
        }

        val results = FloatArray(1)

        // 0.1 Dynamic Auto-Protect Evaluation (In-Memory, Zero Silence Zones DB Pollution)
        if (activeAutoPlace != null) {
            Location.distanceBetween(
                location.latitude,
                location.longitude,
                activeAutoPlace!!.latitude,
                activeAutoPlace!!.longitude,
                results
            )
            val dist = results[0]
            val maxAllowedRadius = activeAutoRule?.defaultRadius ?: 150f
            if (dist > (maxAllowedRadius + HYSTERESIS_BUFFER_METERS)) {
                val count = exitConfirmationCounts.getOrDefault(AUTO_PROTECT_ZONE_ID, 0) + 1
                exitConfirmationCounts[AUTO_PROTECT_ZONE_ID] = count
                if (count >= 2 || dist > (maxAllowedRadius + 8f)) {
                    val leftName = activeAutoPlace!!.name
                    soundManager.releaseZoneAndRestore(AUTO_PROTECT_ZONE_ID, forceFullRestore = true)
                    notifier.showSilenceZoneNotification(leftName, isSilenced = false)
                    Log.i(TAG, "Exited auto-protected institution \"$leftName\". Restored ringer.")
                    activeAutoPlace = null
                    activeAutoRule = null
                    activeAutoPriorMode = null
                    exitConfirmationCounts.remove(AUTO_PROTECT_ZONE_ID)
                }
            } else {
                exitConfirmationCounts.remove(AUTO_PROTECT_ZONE_ID)
            }
        }

        // 1. Process Active Silence Zones
        for (zone in activeZones) {
            Location.distanceBetween(
                location.latitude,
                location.longitude,
                zone.latitude,
                zone.longitude,
                results
            )
            val distanceMeters = results[0]

            val effectiveRadius = zone.radius.coerceAtLeast(com.silentzone.geofence.GeofenceManager.MIN_ZONE_RADIUS_METERS)

            val position = ProximityPolicy.classify(distanceMeters, effectiveRadius, location.accuracy)
            if (position == ProximityPolicy.Position.INSIDE) {
                // Device is clearly inside zone radius: clear any pending exit confirmation
                exitConfirmationCounts.remove(zone.id)

                if (!zone.currentlySilenced) {
                    if (zone.dwellMinutes <= 0) {
                        val count = entryConfirmationCounts.getOrDefault(zone.id, 0) + 1
                        entryConfirmationCounts[zone.id] = count
                        // Require 2 consecutive clean fixes inside, or 1 fix deep inside (<= 85% radius)
                        if (count >= 2 || distanceMeters <= (effectiveRadius * 0.85f)) {
                            silenceZone(zone)
                            entryConfirmationCounts.remove(zone.id)
                        }
                    } else {
                        // Dwell mode: verify loiter duration
                        val entryTime = zoneDwellStartTime.computeIfAbsent(zone.id) { SystemClock.elapsedRealtime() }
                        val elapsedMillis = SystemClock.elapsedRealtime() - entryTime
                        val requiredMillis = zone.dwellMinutes * 60_000L
                        if (elapsedMillis >= requiredMillis) {
                            silenceZone(zone)
                            zoneDwellStartTime.remove(zone.id)
                        }
                    }
                }
            } else if (position == ProximityPolicy.Position.OUTSIDE) {
                // Device has stepped outside the zone (beyond boundary + buffer)
                entryConfirmationCounts.remove(zone.id)
                zoneDwellStartTime.remove(zone.id)

                if (zone.currentlySilenced) {
                    val exitCount = exitConfirmationCounts.getOrDefault(zone.id, 0) + 1
                    exitConfirmationCounts[zone.id] = exitCount
                    // Require two consecutive fixes outside the accuracy-adjusted exit boundary.
                    if (exitCount >= 2) {
                        restoreZone(zone, location)
                        exitConfirmationCounts.remove(zone.id)
                    }
                }
            }
            else {
                entryConfirmationCounts.remove(zone.id)
                exitConfirmationCounts.remove(zone.id)
                zoneDwellStartTime.remove(zone.id)
            }
            // Note: In the 6m buffer deadband (between radius and radius + 6m),
            // neither enter nor exit is fired, completely eliminating boundary oscillation.
        }

        // 2. Process Armed Travel Alarms (Instant arrival detection)
        for (alarm in armedAlarms) {
            if (alarm.hasTriggeredThisTrip || !alarm.isArmed) continue

            Location.distanceBetween(
                location.latitude,
                location.longitude,
                alarm.latitude,
                alarm.longitude,
                results
            )
            val distanceMeters = results[0]

            if (ProximityPolicy.classify(distanceMeters, alarm.radius, location.accuracy) == ProximityPolicy.Position.INSIDE) {
                // Device has arrived within the destination perimeter!
                if (triggeringAlarmIds.add(alarm.id)) {
                    Log.i(TAG, "Arrival detected for TravelAlarm ${alarm.name} ($distanceMeters m <= ${alarm.radius}m). Firing alarm!")
                    try {
                        triggerAlarm(alarm)
                    } finally {
                        triggeringAlarmIds.remove(alarm.id)
                    }
                }
            }
        }
    }

    private suspend fun silenceZone(zone: com.silentzone.data.model.SilenceZone) {
        val currentMode = soundManager.getCurrentRingerMode()
        val success = soundManager.captureAndApplyZone(zone.id, zone.targetMode)
        if (success) {
            db.silenceZoneDao().updateSilenceState(
                id = zone.id,
                silenced = true,
                priorMode = currentMode
            )
            notifier.showSilenceZoneNotification(zone.name, isSilenced = true, targetMode = zone.targetMode)
            Log.d(TAG, "Instant Silence applied for ${zone.name} (targetMode=${zone.targetMode})")
        }
    }

    private suspend fun restoreZone(zone: com.silentzone.data.model.SilenceZone, location: Location) {
        val otherActiveZones = db.silenceZoneDao().getActiveZones().filter { it.id != zone.id }
        val dist = FloatArray(1)
        val isInsideOtherZone = otherActiveZones.any { other ->
            Location.distanceBetween(
                location.latitude,
                location.longitude,
                other.latitude,
                other.longitude,
                dist
            )
            dist[0] <= other.radius.coerceAtLeast(com.silentzone.geofence.GeofenceManager.MIN_ZONE_RADIUS_METERS)
        }
        val shouldForceRestore = !isInsideOtherZone && (activeAutoPlace == null)
        soundManager.releaseZoneAndRestore(zone.id, forceFullRestore = shouldForceRestore)
        db.silenceZoneDao().updateSilenceState(
            id = zone.id,
            silenced = false,
            priorMode = zone.priorRingerMode
        )
        notifier.showSilenceZoneNotification(zone.name, isSilenced = false, targetMode = zone.targetMode)
        Log.d(TAG, "Exit detected for ${zone.name}. Released sound lock (forceFull=$shouldForceRestore, insideOther=$isInsideOtherZone) and restored prior state.")
    }

    private suspend fun triggerAlarm(alarm: TravelAlarm) {
        Log.d(TAG, "TravelAlarm ${alarm.name} triggered on arrival!")
        if (db.travelAlarmDao().claimTrigger(alarm.id) == 0) return
        geofenceManager.removeTravelAlarmGeofence(alarm.id)

        val serviceIntent = Intent(this, AlarmVibrationService::class.java).apply {
            action = AlarmVibrationService.ACTION_START_ALARM
            putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarm.id)
            putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarm.name)
            putExtra(AlarmVibrationService.EXTRA_VIBRATION_ONLY, alarm.vibrationOnly)
            putExtra(AlarmVibrationService.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "App task removed from Recents. System geofences remain active.")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (activeAutoPlace != null) {
            try {
                soundManager.releaseZoneAndRestore(AUTO_PROTECT_ZONE_ID)
                notifier.showSilenceZoneNotification(activeAutoPlace!!.name, isSilenced = false)
            } catch (ignored: Exception) {}
        }

        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (ignored: Exception) {}

        serviceScope.cancel()
        _isServiceRunning.value = false
        _currentLocation.value = null
        triggeringAlarmIds.clear()
        zoneDwellStartTime.clear()
        Log.d(TAG, "RealtimeLocationService destroyed.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
