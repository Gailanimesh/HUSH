package com.silentzone.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.silentzone.alarm.AlarmVibrationService
import com.silentzone.alarm.TravelAlarmNotifier
import com.silentzone.data.db.SilentZoneDatabase
import com.silentzone.data.model.ZoneTrackingState
import com.silentzone.sound.SoundProfileManager
import com.silentzone.sound.ZoneSoundMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import com.silentzone.location.RealtimeLocationService
import com.silentzone.location.ProximityPolicy
import android.os.SystemClock

/**
 * Lightweight BroadcastReceiver for geofence transition callbacks.
 * Adheres to PRD §4.3 & §4.4:
 * - Feature A: DWELL -> Mutes sound; EXIT -> Restores sound profile.
 * - Feature B: ENTER -> Fires vibration alarm (one-shot per trip).
 */
class GeofenceBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GeofenceReceiver"
        private const val PREFIX_ZONE = "zone_"
        private const val PREFIX_ALARM = "alarm_"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val geofencingEvent = GeofencingEvent.fromIntent(intent)
        if (geofencingEvent == null) {
            Log.e(TAG, "GeofencingEvent is null")
            return
        }

        if (geofencingEvent.hasError()) {
            val errorMessage = GeofenceStatusCodes.getStatusCodeString(geofencingEvent.errorCode)
            Log.e(TAG, "Geofencing error code: ${geofencingEvent.errorCode}, message: $errorMessage")
            return
        }

        val transitionType = geofencingEvent.geofenceTransition
        val triggeringGeofences = geofencingEvent.triggeringGeofences ?: return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                RealtimeLocationService.transitionMutex.withLock {
                    // A healthy realtime stream owns transitions. Fall back to Play Services
                    // when it stops or loses fresh fixes, rather than applying two policies.
                    val live = RealtimeLocationService.currentLocation.value
                    if (RealtimeLocationService.isServiceRunning.value && live != null &&
                        ProximityPolicy.usableFix(live.hasAccuracy(), live.accuracy,
                            SystemClock.elapsedRealtime() - live.elapsedRealtimeNanos / 1_000_000L)) {
                        return@withLock
                    }
                    val db = SilentZoneDatabase.getDatabase(context)
                    val soundManager = SoundProfileManager(context)
                    val notifier = TravelAlarmNotifier(context)
                    val geofenceManager = GeofenceManager(context)

                    for (geofence in triggeringGeofences) {
                        val requestId = geofence.requestId

                        when {
                            requestId.startsWith(PREFIX_ZONE) -> {
                                val zoneId = requestId.removePrefix(PREFIX_ZONE).toLongOrNull() ?: continue
                                handleSilenceZoneTransition(
                                    zoneId = zoneId,
                                    transitionType = transitionType,
                                    db = db,
                                    soundManager = soundManager,
                                    notifier = notifier
                                )
                            }

                            requestId.startsWith(PREFIX_ALARM) -> {
                                val alarmId = requestId.removePrefix(PREFIX_ALARM).toLongOrNull() ?: continue
                                handleTravelAlarmTransition(
                                    alarmId = alarmId,
                                    transitionType = transitionType,
                                    context = context,
                                    db = db,
                                    geofenceManager = geofenceManager
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing geofence transition", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleSilenceZoneTransition(
        zoneId: Long,
        transitionType: Int,
        db: SilentZoneDatabase,
        soundManager: SoundProfileManager,
        notifier: TravelAlarmNotifier
    ) {
        val zone = db.silenceZoneDao().getZoneById(zoneId) ?: return
        if (!zone.isActive) return

        val stateDao = db.zoneTrackingStateDao()
        val now = System.currentTimeMillis()

        // Persist transient tracking state so process death/reboot does not erase
        // an in-progress dwell period.
        if (transitionType == Geofence.GEOFENCE_TRANSITION_ENTER && zone.dwellMinutes > 0 && !zone.currentlySilenced) {
            stateDao.upsert(
                ZoneTrackingState(
                    zoneId = zoneId,
                    state = ZoneTrackingState.State.DWELLING,
                    stateSinceEpochMs = now,
                    dwellDeadlineEpochMs = now + zone.dwellMinutes * 60_000L
                )
            )
        }

        val shouldSilence = (transitionType == Geofence.GEOFENCE_TRANSITION_DWELL && zone.dwellMinutes > 0) ||
                (transitionType == Geofence.GEOFENCE_TRANSITION_ENTER && zone.dwellMinutes <= 0)

        when {
            shouldSilence -> {
                if (!zone.currentlySilenced) {
                    val currentMode = soundManager.getCurrentRingerMode()
                    val success = soundManager.captureAndApplyZone(zoneId, zone.targetMode)
                    if (success) {
                        db.silenceZoneDao().updateSilenceState(
                            id = zoneId,
                            silenced = true,
                            priorMode = currentMode
                        )
                        stateDao.upsert(
                            ZoneTrackingState(
                                zoneId = zoneId,
                                state = ZoneTrackingState.State.SILENCED,
                                stateSinceEpochMs = now,
                                lastVerifiedAtEpochMs = now
                            )
                        )
                        notifier.showSilenceZoneNotification(zone.name, isSilenced = true, targetMode = zone.targetMode)
                        Log.d(TAG, "Silence triggered for ${zone.name} (transition=$transitionType, targetMode=${zone.targetMode})")
                    }
                }
            }

            transitionType == Geofence.GEOFENCE_TRANSITION_EXIT -> {
                // Exit zone -> revert to prior sound profile via releaseZoneAndRestore
                if (zone.currentlySilenced) {
                    val otherSilenced = db.silenceZoneDao().getSilencedZones().filter { it.id != zoneId }
                    val shouldForceRestore = otherSilenced.isEmpty()
                    soundManager.releaseZoneAndRestore(zoneId, forceFullRestore = shouldForceRestore)
                    db.silenceZoneDao().updateSilenceState(
                        id = zoneId,
                        silenced = false,
                        priorMode = zone.priorRingerMode
                    )
                    stateDao.upsert(
                        ZoneTrackingState(
                            zoneId = zoneId,
                            state = ZoneTrackingState.State.OUTSIDE,
                            stateSinceEpochMs = now,
                            lastVerifiedAtEpochMs = now
                        )
                    )
                    notifier.showSilenceZoneNotification(zone.name, isSilenced = false, targetMode = zone.targetMode)
                    Log.d(TAG, "Exit triggered for ${zone.name}; released sound lock (forceFull=$shouldForceRestore) and restored prior state.")
                }
            }
        }
    }

    private suspend fun handleTravelAlarmTransition(
        alarmId: Long,
        transitionType: Int,
        context: Context,
        db: SilentZoneDatabase,
        geofenceManager: GeofenceManager
    ) {
        if (transitionType != Geofence.GEOFENCE_TRANSITION_ENTER) return

        val alarm = db.travelAlarmDao().getAlarmById(alarmId) ?: return

        // PRD §2.2: One-shot per trip — only fires if armed and not yet triggered
        if (alarm.isArmed && !alarm.hasTriggeredThisTrip) {
            Log.d(TAG, "Enter triggered for TravelAlarm: ${alarm.name} (${alarm.id}). Firing alert (vibrationOnly=${alarm.vibrationOnly})")

            // Update state in Room
            if (db.travelAlarmDao().claimTrigger(alarmId) == 0) return
            geofenceManager.removeTravelAlarmGeofence(alarmId)

            // Start vibration & alarm service
            val serviceIntent = Intent(context, AlarmVibrationService::class.java).apply {
                action = AlarmVibrationService.ACTION_START_ALARM
                putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarm.name)
                putExtra(AlarmVibrationService.EXTRA_VIBRATION_ONLY, alarm.vibrationOnly)
                putExtra(AlarmVibrationService.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }
    }
}
