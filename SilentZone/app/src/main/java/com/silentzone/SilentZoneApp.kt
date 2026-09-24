package com.silentzone

import android.app.Application
import android.content.Context
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.places.PlaceDiscoveryService
import com.silentzone.data.places.SmartCategoryManager
import com.silentzone.data.repository.CategoryRuleRepository
import com.silentzone.data.repository.SilenceZoneRepository
import com.silentzone.data.repository.TravelAlarmRepository
import com.silentzone.geofence.GeofenceManager
import com.silentzone.location.LocationHelper
import com.silentzone.sound.SoundProfileManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SilentZoneApp : Application() {

    val database by lazy { SilentZoneDatabase.getDatabase(this) }
    val soundProfileManager by lazy { SoundProfileManager(this) }
    val geofenceManager by lazy { GeofenceManager(this) }
    val travelAlarmNotifier by lazy { TravelAlarmNotifier(this) }
    val locationHelper by lazy { LocationHelper(this) }
    val placeDiscoveryService by lazy { PlaceDiscoveryService() }

    val silenceZoneRepository by lazy {
        SilenceZoneRepository(database.silenceZoneDao(), geofenceManager, soundProfileManager)
    }

    val travelAlarmRepository by lazy {
        TravelAlarmRepository(database.travelAlarmDao(), geofenceManager)
    }

    val categoryRuleRepository by lazy {
        CategoryRuleRepository(database.categoryRuleDao())
    }

    val smartCategoryManager by lazy {
        SmartCategoryManager(categoryRuleRepository, silenceZoneRepository, placeDiscoveryService)
    }

    override fun onCreate() {
        super.onCreate()

        // Install process-level crash shield for background thread SecurityExceptions and Android 12+ FGS restrictions
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("SilentZoneApp", "Uncaught exception on thread ${thread.name}", throwable)
            val isRecoverableBackground = (thread.name != "main") && (
                throwable is SecurityException ||
                throwable.cause is SecurityException ||
                throwable is android.os.RemoteException ||
                throwable.cause is android.os.RemoteException ||
                throwable.javaClass.name.contains("ForegroundService") ||
                throwable.cause?.javaClass?.name?.contains("ForegroundService") == true ||
                throwable is java.io.IOException
            )
            if (isRecoverableBackground) {
                android.util.Log.w("SilentZoneApp", "Safely caught background non-fatal exception (${throwable.javaClass.simpleName}) on ${thread.name} to preserve 100% app stability.")
            } else {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        // Ensure notification channels exist
        travelAlarmNotifier

        // Initialize osmdroid native map configuration with high-performance tile caching
        val osmConfig = org.osmdroid.config.Configuration.getInstance()
        osmConfig.load(this, getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        osmConfig.userAgentValue = packageName
        osmConfig.cacheMapTileCount = 24.toShort()
        osmConfig.tileDownloadThreads = 8.toShort()
        osmConfig.tileFileSystemCacheMaxBytes = 150L * 1024 * 1024
        osmConfig.tileFileSystemCacheTrimBytes = 100L * 1024 * 1024

        // Ensure category defaults and geofences are registered
        CoroutineScope(Dispatchers.IO).launch {
            categoryRuleRepository.initializeDefaults()
            if (geofenceManager.hasRequiredPermissions()) {
                silenceZoneRepository.syncGeofences()
                travelAlarmRepository.syncGeofences()
            }

            // Foreground service only requires FINE/COARSE location permission to start
            if (com.silentzone.location.LocationMonitorController.hasLocationPermission(this@SilentZoneApp)) {
                val activeZones = silenceZoneRepository.getActiveZones()
                val armedAlarms = travelAlarmRepository.getArmedAlarms()
                val enabledRules = categoryRuleRepository.getEnabledRules()
                com.silentzone.location.LocationMonitorController.checkAndSync(
                    this@SilentZoneApp,
                    activeZones.size,
                    armedAlarms.size,
                    enabledRules.size
                )
            }
        }
    }
}
