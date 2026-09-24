# System State Snapshot

**Date:** 2026-09-20
**App Name:** Hush (*Ambient Shield & Transit Alarms*)
**Build Status:** Clean compile, unit tests passing (`testDebugUnitTest`), production release APK generated (`assembleRelease`)

## Repository Structure
```
SilentZone/
├── .gitignore                   # Ignores local.properties, build caches, and IDE configs
├── TASKS.md                     # Completed task backlog
├── PROGRESS.md                  # Append-only engineering log
├── STATE.md                     # Current snapshot (this file)
├── PRD.md                       # Canonical requirements reference
├── build.gradle.kts             # Root build script
├── settings.gradle.kts          # Plugin management & project include
├── gradle.properties            # JVM & Android build properties
└── app/
    ├── build.gradle.kts         # App module configuration
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/silentzone/
        │   │   ├── SilentZoneApp.kt
        │   │   ├── alarm/
        │   │   │   ├── AlarmAlertActivity.kt         # Full-screen wake alarm with hardware button silencing
        │   │   │   ├── AlarmVibrationService.kt      # Foreground arrival alarm vibration service
        │   │   │   ├── TravelAlarmDismissReceiver.kt
        │   │   │   └── TravelAlarmNotifier.kt        # BigTextStyle expandable drop-down notifications
        │   │   ├── data/
        │   │   │   ├── db/
        │   │   │   │   ├── CategoryRuleDao.kt
        │   │   │   │   ├── SilenceZoneDao.kt         # Manual zone queries (isAutoDetected = 0) & auto purge
        │   │   │   │   ├── SilentZoneDatabase.kt
        │   │   │   │   └── TravelAlarmDao.kt
        │   │   │   ├── model/
        │   │   │   │   ├── CategoryRule.kt
        │   │   │   │   ├── SilenceZone.kt
        │   │   │   │   └── TravelAlarm.kt
        │   │   │   ├── places/
        │   │   │   │   ├── DiscoveredPlace.kt
        │   │   │   │   ├── PlaceDiscoveryService.kt
        │   │   │   │   └── SmartCategoryManager.kt  # In-memory institution matching without DB writes
        │   │   │   └── repository/
        │   │   │       ├── CategoryRuleRepository.kt
        │   │   │       ├── SilenceZoneRepository.kt
        │   │   │       └── TravelAlarmRepository.kt
        │   │   ├── geofence/
        │   │   │   ├── GeofenceBroadcastReceiver.kt
        │   │   │   └── GeofenceManager.kt
        │   │   ├── location/
        │   │   │   ├── LocationHelper.kt
        │   │   │   ├── LocationMonitorController.kt
        │   │   │   └── RealtimeLocationService.kt    # In-memory auto-protect & 3-tier power management
        │   │   ├── receiver/
        │   │   │   ├── BootReceiver.kt
        │   │   │   └── WatchdogReceiver.kt
        │   │   ├── sound/
        │   │   │   └── SoundProfileManager.kt       # Multi-zone capture/restore lock mechanism
        │   │   └── ui/
        │   │       ├── MainActivity.kt               # Theme mode observer
        │   │       ├── dashboard/
        │   │       │   ├── AddItemDialogs.kt         # AppleSegmentedControl, fluid sliders, grouped cards
        │   │       │   ├── DashboardScreen.kt        # Full-width 3-tab layout & 1-tap theme switcher
        │   │       │   ├── DashboardViewModel.kt     # Theme persistence, manual zone filtering, auto-purge
        │   │       │   ├── SilenceZoneComponents.kt
        │   │       │   ├── SmartCategoryScreen.kt    # Dedicated auto-protected places hub
        │   │       │   └── TravelAlarmComponents.kt
        │   │       ├── map/
        │   │       │   └── InteractiveMapPicker.kt
        │   │       ├── permission/
        │   │       │   └── PermissionHandler.kt
        │   │       └── theme/
        │   │           ├── Color.kt                  # Obsidian dark & iOS light tokens
        │   │           ├── Theme.kt                  # AppThemeMode (SYSTEM, LIGHT, DARK)
        │   │           └── Type.kt
        │   └── res/
        │       ├── drawable/
        │       │   └── ic_hush_logo.xml              # Scalable vector beacon & wave icon
        │       └── values/strings.xml
        └── test/java/com/silentzone/
            ├── GeofenceIdParsingTest.kt
            ├── RealtimeProximityEvaluationTest.kt
            ├── SilenceZoneModelTest.kt
            ├── SmartCategoryModelTest.kt
            └── TravelAlarmModelTest.kt
```

## Key Modules & Features
- **In-App Theme Profile Switcher (`Theme.kt`, `DashboardScreen.kt`, `DashboardViewModel.kt`):**
  - Persistent `AppThemeMode` (`SYSTEM`, `LIGHT`, `DARK`) in `hush_prefs`.
  - TopAppBar quick action button toggling between Auto, Light, and Dark modes.
  - Native Apple dark (`#0A0E17`, `#141A29`, `#1E2638`) and light (`#F4F6F9`, `#FFFFFF`, `#E2E8F0`) design palettes.
- **Apple-Grade Dialogs & Segmented Controls (`AddItemDialogs.kt`, `SmartCategoryScreen.kt`):**
  - `AppleSegmentedControl` with gliding capsule highlight for `Vibrate | Silent | DND`.
  - Continuous fluid sliders (no discrete dots) for Detection Radius (100m–1000m) and Dwell Delay (0–30 min).
  - Inset grouped cards for coordinate entries and companion "Use GPS" & "Pick on Map" buttons.
  - Responsive full-width 3-tab bar: `Zones (N) | Alarms (N) | Auto-Protect`.
- **Filtered Nearby Silent Places Search & Discovery (`SmartCategoryScreen.kt`, `PlaceDiscoveryService.kt`, `SmartCategoryManager.kt`):**
  - Explicit, user-driven discovery replacing buggy automatic background muting.
  - Multi-select category filters: Places of Worship, Theaters & Cinemas, Offices & Meeting Areas, Cafes & Study Lounges, Libraries, Colleges, Healthcare.
  - User-controlled search radius: fluid continuous slider (300m to 5000m) with 1-tap quick preset pills (`500m`, `1 km`, `2 km`, `3 km`, `5 km`).
  - Resilient parallel scanning: concurrently queries Photon API, Android Geocoder, and Overpass with 3-second timeouts and regex tag/name pattern matching (e.g. "cinema theater", "church", "multiplex", "coworking", "cafe").
  - 1-tap redirect flow: tapping any discovered place redirects to Silence Zones (Tab 0) and pops open `AddSilenceZoneDialog` pre-filled with Name, Latitude, and Longitude, leaving Radius, Dwell, and Sound Mode manually selectable by the user before zone creation.
- **Google Maps-Grade Map Picker & Fast POI Snapping (`InteractiveMapPicker.kt`, `PlaceDiscoveryService.kt`):**
  - High-DPI 512px Retina tiles (`&scale=2`) for razor-sharp vector-like roads and labels.
  - Iconic Google Maps red teardrop destination pin with sharp bottom anchor and ground shadow.
  - Instant building name snapping (< 80ms) via `fastLocalLookup`: checks thread-safe in-memory LRU cache (`poiCache` / `reverseNameCache`) and local on-device Android `Geocoder.getFromLocation()`, registering tapped building names into the app instantly without waiting for network round-trips.
  - Multi-candidate POI discovery chip row (`LazyRow`): tapping nearby venues (e.g. Pablo Shoe Studio vs Door House) snaps pin and centers circle.
  - Camera viewport offset positioning circle and pin cleanly above the bottom card.
  - Dual concurrent search combining Android Geocoder (local venues) and Photon OSM (global POIs) with in-memory LRU caching.
  - Unwanted tap popup `InfoWindow` completely removed.
- **Card Design Polish (`SmartCategoryScreen.kt`):**
  - Cleaned up discovered place cards: removed redundant "Add Zone" pill adjacent to the "Map" button, eliminating crowded appearance while keeping full-card tap-to-add functionality and direct map viewing.
- **Single-Source Audio Alarm Architecture (`AlarmVibrationService.kt`, `TravelAlarmNotifier.kt`):**
  - Eliminated double audio/echo: notification channel sound disabled (`setSound(null, null)`), delegating playback strictly to `AlarmVibrationService`'s looping `MediaPlayer`.
  - Atomic deduplication guard (`isAlarmActive` flag) preventing duplicate dispatches.
- **Continuous High-Accuracy GPS Real-Time Monitoring (`RealtimeLocationService.kt`):**
  - Rock-solid continuous 2s updates (1s fastest) with `PRIORITY_HIGH_ACCURACY` and 0m threshold.
  - Eliminated disruptive listener teardown/reconnect cycles.
  - Multipath GPS accuracy filter: rejects fixes with accuracy > 70m to prevent indoor false arrivals.
  - Instant arrival detection without restrictive outside-buffer blocking.
- **Custom Alarm Tone Selection (`AddItemDialogs.kt`, `MainActivity.kt`, `TravelAlarm.kt`):**
  - Native system ringtone picker integration (`RingtoneManager.ACTION_RINGTONE_PICKER`) for previewing and picking custom alarm sounds.
  - Room DB migration `MIGRATION_4_5` (v4 -> v5) adding `ringtoneUri` and `ringtoneTitle`.
  - Alarm cards display active tone chip (`🔔 <Tone Name>`).
- **Verification:**
  - `testDebugUnitTest`: 100% passing across all 25 unit test tasks.
  - `assembleDebug`: 100% passing debug APK build in 6s.
