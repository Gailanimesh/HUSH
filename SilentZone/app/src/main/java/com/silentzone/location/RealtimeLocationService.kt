package com.silentzone.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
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
import com.silentzone.R
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.location.ProximityPolicy.Position
import com.silentzone.location.ProximityPolicy.Tier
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

/**
 * Foreground location service that gives zones and arrival alarms second-level response.
 *
 * Power is tiered by distance to the nearest boundary (see [ProximityPolicy.tierFor]):
 * GPS every few seconds only when a boundary is close; Wi-Fi/cell fixes every 20–60 s otherwise.
 * Play Services geofences stay registered underneath as a backstop.
 */
class RealtimeLocationService : Service() {

    companion object {
        /** Serialises every zone/alarm transition across this service, receivers and recovery. */
        internal val transitionMutex = Mutex()

        private const val TAG = "RealtimeLocationService"
        const val ACTION_START_MONITORING = "com.silentzone.ACTION_START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.silentzone.ACTION_STOP_MONITORING"

        /** Anything faster is a multipath spike (covers high-speed rail at ~360 km/h). */
        private const val MAX_PLAUSIBLE_SPEED_MPS = 100f
        private const val TIER_DOWNGRADE_DELAY_MS = 90_000L

        private val _currentLocation = MutableStateFlow<Location?>(null)
        val currentLocation: StateFlow<Location?> = _currentLocation.asStateFlow()

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

        private val _tier = MutableStateFlow<Tier?>(null)
        val tier: StateFlow<Tier?> = _tier.asStateFlow()

        /**
         * True when this service is running with a recent precise fix, meaning it owns
         * transitions and geofence callbacks should stand down.
         */
        fun isHealthy(): Boolean {
            val live = _currentLocation.value ?: return false
            val age = SystemClock.elapsedRealtime() - live.elapsedRealtimeNanos / 1_000_000L
            return _isServiceRunning.value && _tier.value == Tier.NEAR &&
                ProximityPolicy.usableFix(live.hasAccuracy(), live.accuracy, age)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var db: SilentZoneDatabase

    // Only touched while holding transitionMutex.
    private val entryConfirmations = HashMap<Long, Int>()
    private val exitConfirmations = HashMap<Long, Int>()
    private var lastAcceptedFix: Location? = null
    private var lastAcceptedElapsedMs = 0L
    @Volatile private var currentTier: Tier? = null
    @Volatile private var lastTierChangeElapsedMs = 0L
    private var lastStatusText: String? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val fix = result.lastLocation ?: return
            serviceScope.launch {
                try {
                    transitionMutex.withLock { evaluate(fix) }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to evaluate location", e)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!promoteToForeground()) return
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        db = SilentZoneDatabase.getDatabase(this)
        // Start precise so the first decision is made on a good fix; evaluate() relaxes it.
        requestUpdates(Tier.NEAR)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MONITORING) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Every startForegroundService() must be answered with startForeground().
        if (!promoteToForeground()) return START_NOT_STICKY
        WatchdogReceiver.scheduleHeartbeat(this)
        return START_STICKY
    }

    private fun promoteToForeground(): Boolean = try {
        val notification = buildStatusNotification(lastStatusText ?: getString(R.string.monitor_status_starting))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                TravelAlarmNotifier.NOTIF_ID_REALTIME_MONITOR,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(TravelAlarmNotifier.NOTIF_ID_REALTIME_MONITOR, notification)
        }
        true
    } catch (e: Exception) {
        // ForegroundServiceStartNotAllowedException / missing permission: nothing we can do here.
        Log.e(TAG, "Could not enter foreground", e)
        stopSelf()
        false
    }

    private fun buildStatusNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        TravelAlarmNotifier(this) // ensures channels exist
        return NotificationCompat.Builder(this, TravelAlarmNotifier.CHANNEL_REALTIME_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_hush)
            .setContentTitle(getString(R.string.monitor_title))
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateStatus(text: String) {
        if (text == lastStatusText) return
        lastStatusText = text
        try {
            getSystemService(NotificationManager::class.java)
                ?.notify(TravelAlarmNotifier.NOTIF_ID_REALTIME_MONITOR, buildStatusNotification(text))
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission missing; status not updated")
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(tier: Tier) {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            Log.w(TAG, "Location permission revoked; stopping")
            stopSelf()
            return
        }

        val request = when (tier) {
            Tier.NEAR -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4_000L)
                .setMinUpdateIntervalMillis(2_000L)
            Tier.MID -> LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 20_000L)
                .setMinUpdateIntervalMillis(10_000L)
            Tier.FAR -> LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 60_000L)
                .setMinUpdateIntervalMillis(30_000L)
        }.setWaitForAccurateLocation(false).build()

        // Recorded before the async result so a burst of fixes cannot queue duplicate requests.
        currentTier = tier
        lastTierChangeElapsedMs = SystemClock.elapsedRealtime()
        try {
            // Re-requesting with the same callback replaces the previous request.
            fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
                .addOnSuccessListener {
                    _isServiceRunning.value = true
                    _tier.value = tier
                    Log.d(TAG, "Location updates: $tier")
                }
                .addOnFailureListener { error ->
                    Log.e(TAG, "Location subscription failed", error)
                    _isServiceRunning.value = false
                    stopSelf()
                }
        } catch (e: Exception) {
            Log.e(TAG, "Could not request location updates", e)
            stopSelf()
        }
    }

    private suspend fun evaluate(location: Location) {
        val zones = db.silenceZoneDao().getActiveZones()
        val alarms = db.travelAlarmDao().getArmedAlarms()
        if (!ProximityPolicy.needsTracking(zones.size, alarms.size)) {
            Log.d(TAG, "Nothing to watch; stopping")
            stopSelf()
            return
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val fixElapsed = location.elapsedRealtimeNanos / 1_000_000L
        val age = nowElapsed - fixElapsed

        if (ProximityPolicy.usableForTier(location.hasAccuracy(), location.accuracy, age)) {
            _currentLocation.value = location
            adjustTier(location, zones, alarms, nowElapsed)
        }

        if (!ProximityPolicy.usableFix(location.hasAccuracy(), location.accuracy, age)) {
            // Too vague to act on. Confirmation streaks restart, but dwell timers keep running:
            // GPS degrades indoors exactly when someone is sitting in a cinema or chapel.
            entryConfirmations.clear()
            exitConfirmations.clear()
            refreshStatus(zones, alarms, location)
            return
        }
        if (fixElapsed <= lastAcceptedElapsedMs) return

        lastAcceptedFix?.let { previous ->
            val dt = (fixElapsed - lastAcceptedElapsedMs) / 1000f
            if (dt in 0.5f..30f) {
                val speed = ZoneTransitions.distanceMeters(previous, location.latitude, location.longitude) / dt
                if (speed > MAX_PLAUSIBLE_SPEED_MPS) {
                    Log.w(TAG, "Ignoring implausible jump (${speed.toInt()} m/s)")
                    return
                }
            }
        }
        lastAcceptedFix = location
        lastAcceptedElapsedMs = fixElapsed

        evaluateZones(location, zones)
        evaluateAlarms(location, alarms)
        refreshStatus(db.silenceZoneDao().getActiveZones(), db.travelAlarmDao().getArmedAlarms(), location)
    }

    private fun adjustTier(location: Location, zones: List<SilenceZone>, alarms: List<TravelAlarm>, nowElapsed: Long) {
        val nearest = (zones.map { ProximityPolicy.boundaryDistance(ZoneTransitions.distanceMeters(location, it.latitude, it.longitude), it.radius) } +
            alarms.map { ProximityPolicy.boundaryDistance(ZoneTransitions.distanceMeters(location, it.latitude, it.longitude), it.radius) })
            .minOrNull() ?: Float.POSITIVE_INFINITY
        // While the phone is held quiet we always want prompt exit detection.
        val holding = zones.any { it.currentlySilenced }
        val speed = if (location.hasSpeed()) location.speed else 0f
        val wanted = if (holding) Tier.NEAR else ProximityPolicy.tierFor(nearest, location.accuracy, speed)

        val current = currentTier ?: return requestUpdates(wanted)
        if (wanted == current) return
        val upgrading = wanted.ordinal < current.ordinal
        if (upgrading || nowElapsed - lastTierChangeElapsedMs >= TIER_DOWNGRADE_DELAY_MS) {
            requestUpdates(wanted)
        }
    }

    private suspend fun evaluateZones(location: Location, zones: List<SilenceZone>) {
        val now = System.currentTimeMillis()
        for (zone in zones) {
            val distance = ZoneTransitions.distanceMeters(location, zone.latitude, zone.longitude)
            when (ProximityPolicy.classify(distance, zone.radius, location.accuracy)) {
                Position.INSIDE -> {
                    exitConfirmations.remove(zone.id)
                    if (zone.currentlySilenced) continue
                    if (zone.dwellMinutes <= 0) {
                        val count = (entryConfirmations[zone.id] ?: 0) + 1
                        entryConfirmations[zone.id] = count
                        val deepInside = distance <= ProximityPolicy.effectiveRadius(zone.radius) * 0.85f
                        if (count >= 2 || deepInside) {
                            entryConfirmations.remove(zone.id)
                            ZoneTransitions.silence(this, db, zone, location, now)
                        }
                    } else if (now >= ZoneTransitions.dwellDeadline(db, zone, now, location)) {
                        ZoneTransitions.silence(this, db, zone, location, now)
                    }
                }
                Position.OUTSIDE -> {
                    entryConfirmations.remove(zone.id)
                    if (zone.currentlySilenced) {
                        val count = (exitConfirmations[zone.id] ?: 0) + 1
                        exitConfirmations[zone.id] = count
                        if (count >= 2) {
                            exitConfirmations.remove(zone.id)
                            ZoneTransitions.restore(this, db, zone, location, now)
                        }
                    } else if (zone.dwellMinutes > 0) {
                        ZoneTransitions.markOutside(db, zone.id, now, location)
                    }
                }
                Position.UNCERTAIN -> {
                    // In the boundary band: hold the current state, no flapping.
                    entryConfirmations.remove(zone.id)
                    exitConfirmations.remove(zone.id)
                }
            }
        }
    }

    private suspend fun evaluateAlarms(location: Location, alarms: List<TravelAlarm>) {
        for (alarm in alarms) {
            if (!alarm.isArmed || alarm.hasTriggeredThisTrip) continue
            val distance = ZoneTransitions.distanceMeters(location, alarm.latitude, alarm.longitude)
            if (ProximityPolicy.classify(distance, alarm.radius, location.accuracy) == Position.INSIDE) {
                Log.i(TAG, "Arrival at ${alarm.id} (${distance.toInt()} m)")
                ZoneTransitions.fireAlarm(this, db, alarm)
            }
        }
    }

    private fun refreshStatus(zones: List<SilenceZone>, alarms: List<TravelAlarm>, location: Location?) {
        val quiet = zones.firstOrNull { it.currentlySilenced }
        val alarm = alarms.firstOrNull { it.isArmed && !it.hasTriggeredThisTrip }
        val text = when {
            alarm != null && location != null -> {
                val meters = ZoneTransitions.distanceMeters(location, alarm.latitude, alarm.longitude)
                // Coarse steps keep the notification from re-rendering on every fix.
                val stepped = if (meters > 2000f) (meters / 500f).toInt() * 500f else (meters / 100f).toInt() * 100f
                getString(R.string.monitor_status_alarm, alarm.name, ProximityPolicy.formatDistance(stepped))
            }
            alarm != null -> getString(R.string.monitor_status_alarm_pending, alarm.name)
            quiet != null -> getString(R.string.monitor_status_quiet, quiet.name)
            else -> resources.getQuantityString(R.plurals.monitor_status_watching, zones.size, zones.size)
        }
        updateStatus(text)
    }

    override fun onDestroy() {
        try {
            if (::fusedLocationClient.isInitialized) fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (ignored: Exception) {
        }
        serviceScope.cancel()
        _isServiceRunning.value = false
        _tier.value = null
        _currentLocation.value = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
