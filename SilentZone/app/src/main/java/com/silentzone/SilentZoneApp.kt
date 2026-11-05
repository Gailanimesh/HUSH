package com.silentzone

import android.app.Application
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.places.PlacesRepository
import com.silentzone.data.places.SmartCategoryManager
import com.silentzone.data.repository.CategoryRuleRepository
import com.silentzone.data.repository.SilenceZoneRepository
import com.silentzone.data.repository.TravelAlarmRepository
import com.silentzone.geofence.GeofenceManager
import com.silentzone.location.LocationHelper
import com.silentzone.location.WatchdogReceiver
import com.silentzone.sound.SoundProfileManager
import com.silentzone.ui.map.OlaMapAuth

class SilentZoneApp : Application() {

    val database by lazy { SilentZoneDatabase.getDatabase(this) }
    val soundProfileManager by lazy { SoundProfileManager(this) }
    val geofenceManager by lazy { GeofenceManager(this) }
    val locationHelper by lazy { LocationHelper(this) }
    val placesRepository by lazy { PlacesRepository.create(this) }

    val silenceZoneRepository by lazy {
        SilenceZoneRepository(
            database.silenceZoneDao(),
            database.zoneTrackingStateDao(),
            geofenceManager,
            soundProfileManager
        )
    }

    val travelAlarmRepository by lazy {
        TravelAlarmRepository(database.travelAlarmDao(), geofenceManager)
    }

    val categoryRuleRepository by lazy {
        CategoryRuleRepository(database.categoryRuleDao())
    }

    val smartCategoryManager by lazy {
        SmartCategoryManager(categoryRuleRepository)
    }

    override fun onCreate() {
        super.onCreate()

        // Channels must exist before any service posts to them.
        TravelAlarmNotifier(this)

        // Ola map tiles, sprites and glyphs need the key on every request (no-op without a key).
        OlaMapAuth.install(BuildConfig.OLA_MAPS_API_KEY)

        // Application.onCreate also runs for background broadcasts (geofences, boot). Keep it
        // cheap: geofence registration and tracking are driven by TrackingCoordinator and the
        // visible activity, not by every process start.
        WatchdogReceiver.scheduleHeartbeat(this)
    }
}
