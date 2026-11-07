package com.silentzone.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.geofence.GeofenceManager
import com.silentzone.location.ProximityPolicy.Position
import com.silentzone.sound.SoundProfileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single entry point for putting tracking back into a correct state after anything that can
 * break it: reboot, app update, process death (watchdog), or a permission change.
 *
 * 1. Repairs bookkeeping (stale sound holds, silenced-but-disabled zones).
 * 2. Re-registers Play Services geofences (cleared by reboots and updates).
 * 3. If the live service is not already tracking precisely, takes one fresh fix and applies any
 *    missed enter / exit / arrival — Android does not replay geofence events after a reboot.
 * 4. Starts or stops the realtime service to match what is enabled.
 */
object TrackingCoordinator {

    private const val TAG = "TrackingCoordinator"

    enum class Reason {
        APP_START,
        BOOT,
        PACKAGE_REPLACED,
        WATCHDOG,
        PERMISSION_CHANGED
    }

    suspend fun reconcile(context: Context, reason: Reason) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val db = SilentZoneDatabase.getDatabase(app)
        val zoneDao = db.silenceZoneDao()

        RealtimeLocationService.transitionMutex.withLock {
            repairBookkeeping(app, db)
        }

        val activeZones = zoneDao.getActiveZones()
        val armedAlarms = db.travelAlarmDao().getArmedAlarms()
        Log.d(TAG, "reconcile($reason): ${activeZones.size} zones, ${armedAlarms.size} alarms")

        // Without "Allow all the time", or with location off, places and trips can't react while
        // Hush is closed. Say so, or the user won't know until a place fails them.
        val canWatch = hasBackgroundLocation(app)
        if ((activeZones.isNotEmpty() || armedAlarms.isNotEmpty()) &&
            (!canWatch || !LocationHelper(app).isLocationEnabled())
        ) {
            BackgroundHealth.notifyPausedIfDue(app, System.currentTimeMillis())
        } else {
            BackgroundHealth.clearPaused(app)
        }
        if (!canWatch) {
            // Nothing can run from the background; the visible activity starts tracking itself
            // when opened. (With location merely off, the tracker below keeps its request and
            // resumes the moment location comes back.)
            return@withContext
        }

        // Start the tracker first: Android's permission to start a foreground service from the
        // background (exact alarm, boot) only lasts a few seconds. Once running, it takes its own
        // precise fix and applies anything missed.
        val trackerUp = LocationMonitorController.syncMonitoringState(
            app,
            activeZonesCount = activeZones.size,
            armedAlarmsCount = armedAlarms.size
        )

        val geofences = GeofenceManager(app)
        // Geofences persist in Play Services until a reboot, update or force stop. Re-adding them
        // on every watchdog pass while the tracker runs would only trigger needless initial events.
        if (!(reason == Reason.WATCHDOG && trackerUp)) {
            activeZones.forEach { geofences.addSilenceZoneGeofence(it) }
            armedAlarms.forEach { geofences.addTravelAlarmGeofence(it) }
        }

        if ((activeZones.isNotEmpty() || armedAlarms.isNotEmpty()) && !trackerUp) {
            // The tracker could not start: catch up once with a single fix instead.
            val fix = LocationHelper(app).getRecoveryFix()
            if (fix != null) {
                RealtimeLocationService.transitionMutex.withLock {
                    // Re-read under the lock: the live service may have acted meanwhile.
                    applyFix(app, db, zoneDao.getActiveZones(), db.travelAlarmDao().getArmedAlarms(), fix)
                }
                // Draw the leash here so moving away wakes Hush, and restarts the tracker.
                geofences.setLeash(fix.latitude, fix.longitude)
            }
        }
        WatchdogReceiver.scheduleHeartbeat(app)
    }

    private suspend fun repairBookkeeping(context: Context, db: SilentZoneDatabase) {
        val dao = db.silenceZoneDao()
        // A disabled zone can never be holding the phone quiet.
        dao.clearSilenceOnInactiveZones()
        SoundProfileManager(context).pruneHolds(dao.getSilencedZones().map { it.id }.toSet())
        db.zoneTrackingStateDao().deleteOrphans()
    }

    private suspend fun applyFix(
        context: Context,
        db: SilentZoneDatabase,
        zones: List<SilenceZone>,
        alarms: List<TravelAlarm>,
        fix: Location
    ) {
        val now = System.currentTimeMillis()
        for (zone in zones) {
            val distance = ZoneTransitions.distanceMeters(fix, zone.latitude, zone.longitude)
            when (ProximityPolicy.classify(distance, zone.radius, fix.accuracy)) {
                Position.INSIDE -> if (!zone.currentlySilenced) {
                    val due = zone.dwellMinutes <= 0 || now >= ZoneTransitions.dwellDeadline(db, zone, now, fix)
                    if (due) ZoneTransitions.silence(context, db, zone, fix, now)
                }
                Position.OUTSIDE -> if (zone.currentlySilenced) {
                    ZoneTransitions.restore(context, db, zone, fix, now)
                } else {
                    ZoneTransitions.markOutside(db, zone.id, now, fix)
                }
                Position.UNCERTAIN -> Unit
            }
        }
        for (alarm in alarms) {
            val distance = ZoneTransitions.distanceMeters(fix, alarm.latitude, alarm.longitude)
            if (ProximityPolicy.classify(distance, alarm.radius, fix.accuracy) == Position.INSIDE) {
                ZoneTransitions.fireAlarm(context, db, alarm)
            }
        }
    }

    fun hasBackgroundLocation(context: Context): Boolean {
        val foreground = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        val background = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return foreground && background
    }
}
