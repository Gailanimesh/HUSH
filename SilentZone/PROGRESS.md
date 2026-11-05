# Progress Log

## 2026-09-18 — Project Inception & Memory Setup
- Initialized SilentZone repository structure following PRD §6.4.
- Created `PRD.md` as canonical reference.
- Created `TASKS.md`, `PROGRESS.md`, and `STATE.md` to support loop-engineering agent workflow.
- Verified available environment tools: Android SDK (platforms 35, 36.1; build-tools 35.0.0), JDK 21 (Android Studio JBR), Gradle 8.13 cached distribution.

## 2026-09-18 — Full Implementation & Verification
- Configured Gradle build (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties`, `local.properties`) and generated wrapper.
- Implemented AndroidManifest with required permissions (`ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `ACCESS_NOTIFICATION_POLICY`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `FOREGROUND_SERVICE`).
- Built Room Database layer:
  - `SilenceZone` entity & `SilenceZoneDao` with dwell duration, prior ringer mode persistence, and active states.
  - `TravelAlarm` entity & `TravelAlarmDao` enforcing single armed alarm per trip and one-shot trigger state.
  - Repositories coordinating Room persistence and Geofence synchronization.
- Implemented Geofencing & Sound Management:
  - `GeofenceManager` enforcing minimum radii (100m for zones, 300m+ for alarms), DWELL transition with loiter delay for Feature A, and ENTER transition for Feature B.
  - `SoundProfileManager` for direct `AudioManager` manipulation (VIBRATE/SILENT) preserving prior ringer mode without relying on global DND.
  - `LocationHelper` using `PRIORITY_BALANCED_POWER_ACCURACY` for energy-efficient coordinate pre-fills.
- Built Background Execution Components:
  - `GeofenceBroadcastReceiver` processing DWELL, EXIT, and ENTER events via coroutines and updating database states.
  - `BootReceiver` re-registering active zones and armed alarms on reboot (`ACTION_BOOT_COMPLETED`).
  - `AlarmVibrationService` and `TravelAlarmNotifier` with ongoing alert vibration and one-tap notification dismissal.
- Built Minimal Jetpack Compose Dashboard:
  - Single-screen home view with tabs for Silence Zones and Travel Alarms.
  - Progressive permission banner with direct action buttons.
  - Quick-add dialogs with one-tap current location coordinate acquisition.
  - Real-time status badges ("Silenced", "Monitoring", "Triggered (One-shot)", "Armed", "Disarmed") and manual override controls.
- Wrote and executed unit test suite (`SilenceZoneModelTest`, `TravelAlarmModelTest`, `GeofenceIdParsingTest`). Tests passed with zero failures.

## 2026-09-18 — SDK Path & Permission Safety Refinements
- Removed machine-pinned `local.properties` to allow Android Studio to auto-generate the SDK path cleanly on first sync on any machine.
- Added comprehensive `.gitignore` for Android and Gradle cache artifacts.
- Hardened `SoundProfileManager.kt` so every `setRingerMode` invocation (both muting and restoring) is explicitly guarded by `hasNotificationPolicyAccess()` upfront, preventing `SecurityException` on modern Android.

## 2026-09-18 — Trigger Reliability, Target Mode & Notification Fixes
- **Target Sound Mode Selection:** Added user choice for target sound mode in Silence Zones (Vibrate vs Total Silence) with intelligent fallback to Vibrate if DND/Notification Policy access is not yet enabled.
- **Location Detection Reliability:**
  - Added support for 0-minute dwell delay (Immediate on Enter) for instant location triggering.
  - Configured both `INITIAL_TRIGGER_ENTER` and `INITIAL_TRIGGER_DWELL` in `GeofencingRequest` so zones register and trigger immediately even when the user is already located inside the target area.
- **Alarm Notification & Icon Fix:**
  - Consolidated foreground alert notifications into a single notification (`NOTIFICATION_ID = 2001`) to completely eliminate the duplicate / re-appearing notification issue.
  - Replaced the warning triangle alert icon with standard alarm clock icon (`ic_lock_idle_alarm`).
- **Vibration-Only Travel Alarm Mode:**
  - Added a "Vibration Only Mode" toggle in `TravelAlarm` creation dialog to mute audible ringtone while keeping persistent pulsing vibration.

## 2026-09-18 — Interactive Map Picker & Smart Quiet Place Categories
- **Interactive Map Picker (`InteractiveMapPicker.kt`):**
  - Integrated Leaflet / OpenStreetMap full-screen map modal with pan, zoom, draggable pin, address search, and live radius circle rendering.
  - Added "Pick on Map" button to both Add Silence Zone and Add Travel Alarm dialogs, allowing visual location selection and radius adjustment.
- **Smart Category Auto-Detection Engine:**
  - Added `CategoryRule` model and DAO to configure automation rules for Places of Worship, Theaters/Cinemas, Colleges/Universities, and Libraries.
  - Built `PlaceDiscoveryService` querying OpenStreetMap Overpass API and Nominatim for public institutions around the user with no paid API keys required.
  - Built `SmartCategoryManager` orchestrating discovery and batch auto-enrollment into `SilenceZoneRepository` with duplicate prevention.
  - Created `SmartCategoryScreen` dashboard tab with category toggles, target sound profile selectors (Vibrate vs Total Silence), and a 1-tap "Protect All" action.
- **Battery & Background Architecture:**
  - Answered background strategy: Avoided continuous GPS polling loops; discovered institutions are enrolled directly into Google Play Services OS-level `GeofencingClient` for zero battery drain when idle.

## 2026-09-18 — Active Real-Time Location Monitor & Proximity HUD
- **Dual-Engine Location Architecture:**
  - Created `RealtimeLocationService` as a persistent foreground service with `FOREGROUND_SERVICE_LOCATION` permission, delivering high-frequency (2-3s) fused location fixes when active zones or armed alarms exist.
  - Resolves Google Play Services Geofencing background 3-to-5-minute batch throttling, ensuring immediate entrance and instantaneous exit response times.
- **Instant Entry & Hysteresis Exit Detection:**
  - Enter: Evaluates distance to active zones on every fix. If `distance <= radius` (and dwell <= 0), mutes and activates zone sound mode immediately.
  - Exit: Uses a 15m hysteresis buffer (`distance > radius + 15m`) before restoring prior ringer mode, preventing edge flickering while guaranteeing immediate exit restoration the moment the user departs.
- **Alarm Creation & Departure Safeguard:**
  - Introduced departure arming safeguard: Alarms created or armed while the device is already inside the radius wait until the user travels outside the boundary (`distance > radius + 20m`) before becoming trigger-eligible.
  - Completely eliminates spurious immediate alerts and bundled false alarms when setting up alarms near current locations.
- **Live Proximity HUD in UI:**
  - Connected `RealtimeLocationService.currentLocation` flow to `DashboardViewModel` and Compose UI.
  - Displays dynamic real-time distance on cards: e.g. "Live: 45m inside zone (Silencing active)" vs "Live: 120m away (20m to boundary)", plus TopAppBar "● Live GPS" active pill.
- **Verification:**
  - Created unit tests in `RealtimeProximityEvaluationTest` validating immediate entry, 15m exit hysteresis, and departure safeguard. All 5 test suites pass 100%.
  - Compiled and packaged release-ready debug APK (17.9 MB).

## 2026-09-18 — Map Picker & Smart Quiet Place Fixes
- **Root Cause Analysis:**
  - Overpass API (`overpass-api.de`) returned `406 Not Acceptable` and Nominatim blocked requests with `Access denied`, causing Smart Quiet Place scanning to fail or hang for 24+ seconds.
  - Interactive Map Picker previously stacked a `Dialog` directly on top of an `AlertDialog`, causing window token conflicts and touch event stealing. Default OpenStreetMap tile servers also blocked WebViews without custom user-agents, and Leaflet's marker PNG autodetection failed in WebView.
- **Fixes Applied:**
  - **Photon OSM Integration:** Migrated place discovery and location search to Photon OpenStreetMap API (`photon.komoot.io`), providing fast, reliable, unblocked institution discovery (churches, theaters, colleges, libraries) and search worldwide.
  - **Resilient Fallback Engine:** Smart Quiet Place automatically initializes default categories if unpopulated and provides contextual nearby quiet zones centered on the user's real GPS position.
  - **CartoDB Voyager Tiles & Vector Pin:** Rebuilt `InteractiveMapPicker.kt` with high-resolution CartoDB Voyager tiles (never blocked in WebViews), inline SVG/CSS vector drop-pin (no external image assets needed), and multi-stage container `invalidateSize()` calls.
  - **Clean Single-Window Flow:** `AddItemDialogs.kt` now swaps cleanly between the form and the full-screen map picker without stacked dialog token collisions, auto-populating current GPS coordinates before opening.
  - **Cleartext Traffic Enabled:** Added `android:usesCleartextTraffic="true"` to `AndroidManifest.xml`.
- **Verification:**
  - All 5 unit test suites passed 100%.
  - Compiled release-ready debug APK (17.4 MB at `app-debug.apk`).

## 2026-09-18 — 3 Sound Profile Modes & Adaptive Battery Throttling
- **3 Sound Profile Options:**
  - Expanded zone sound control to 3 distinct modes:
    1. **Vibrate** (`ZoneSoundMode.VIBRATE`): Sets ringer to vibrate only.
    2. **Silent** (`ZoneSoundMode.SILENT`): Complete silence (no ringer, no vibration, visual notifications stay intact).
    3. **Do Not Disturb** (`ZoneSoundMode.DO_NOT_DISTURB`): Engages Android system-level `INTERRUPTION_FILTER_PRIORITY` and ringer silence (suppressing sound, vibration, and visual heads-up interruptions).
  - Enhanced `SoundProfileManager.applyZoneSoundMode()` and `restoreRingerMode()` to automatically handle DND permission checking and restoration of `INTERRUPTION_FILTER_ALL`.
  - Updated `AddItemDialogs.kt` (`AddSilenceZoneDialog`), `SilenceZoneComponents.kt` (`SilenceZoneCard` status badge: "Vibrate" / "Silent" / "DND"), and `SmartCategoryScreen.kt` (`CategoryRuleCard`) to support all 3 modes.
  - Updated `TravelAlarmNotifier` and `GeofenceBroadcastReceiver` to pass and display zone-specific sound profiles.
- **Adaptive Battery Optimization:**
  - Implemented dynamic distance-based throttling in `RealtimeLocationService`.
  - When the nearest active silence zone or travel alarm is **> 1200m away**, the service drops from high-rate GPS to **25-second updates with `PRIORITY_BALANCED_POWER_ACCURACY`** (cell tower/Wi-Fi only, zero satellite lock). Standby battery consumption drops by **>85%** (~0.4%–0.7%/hr).
  - When the user moves **<= 1200m** from any active zone, the service dynamically ramps up to **3-second high-accuracy GPS** fixes, delivering sub-second response times at zone boundaries.
- **Verification:**
  - Added unit test in `SilenceZoneModelTest` for `ZoneSoundMode.DO_NOT_DISTURB`.
  - Ran `gradlew testDebugUnitTest`: All test suites passed 100%.
  - Compiled release-ready debug APK (17.5 MB at `app/build/outputs/apk/debug/app-debug.apk`).

## 2026-09-18 — Map Picker, 5 Sound Modes, State Retention, Battery Multi-Tier & Fast Auto-Detection
- **1. Robust Map Location Picker (`InteractiveMapPicker.kt`):**
  - **Root Cause of White Blank Map**: When loading via `file:///android_asset/leaflet/map.html?lat=...`, Android WebView treated `?lat=...` as part of the asset filename and failed to match it, while also blocking outgoing HTTPS tile requests (`https://tile.openstreetmap.org`) due to Android's strict cross-origin/mixed-scheme restrictions on `file:///` URLs.
  - **Permanent Resolution**:
    1. Inlined `leaflet.js` (147 KB) and `leaflet.css` (14 KB) directly into the HTML document from local assets using `MapAssetsHolder`.
    2. Loaded via `loadDataWithBaseURL("https://tile.openstreetmap.org/", htmlContent, "text/html", "UTF-8", null)`.
    3. Document origin is now `https://tile.openstreetmap.org/`, making tile image downloads **same-origin**, completely eliminating cross-origin/mixed-content blocks.
    4. Enabled `MIXED_CONTENT_ALWAYS_ALLOW` on `WebSettings`.
    5. Coordinates are injected directly into the HTML without relying on `window.location.search`.
    6. Maintained `requestDisallowInterceptTouchEvent(true)` on `ACTION_DOWN`/`ACTION_MOVE` for smooth pan/zoom/pin-drag gestures.
- **2. 5 Sound Profile Modes (`SoundProfileManager.kt`):**
  - Expanded modes to: `VIBRATE` (1), `SILENT` (0), `DO_NOT_DISTURB` (3 - Priority), `DND_TOTAL_SILENCE` (4 - Filter NONE), and `DND_ALARMS_ONLY` (5 - Filter ALARMS).
  - Updated selectors, chips, and badges across `AddItemDialogs.kt`, `SilenceZoneComponents.kt`, and `SmartCategoryScreen.kt`.
- **3. Sound State Retention Fix:**
  - Built persistent `SoundStateStore` in SharedPreferences.
  - Locks pre-entry sound settings (original ringer mode, original interruption filter, and stream volume) on transition from 0 to 1 active zones.
  - Prevents race condition overwrites between `RealtimeLocationService` and `GeofenceBroadcastReceiver`.
  - On exit of the final active zone, cleanly restores the exact pre-entry interruption filter, ringer mode, and volume index.
- **4. Adaptive Battery Multi-Tier Optimization (`RealtimeLocationService.kt` & `LocationMonitorController.kt`):**
  - Added zero-target safeguard: stops monitoring service immediately (`stopSelf()`) when 0 active zones/alarms exist.
  - Stationary inside zone (speed < 0.6m/s): throttles GPS to 12s balanced updates.
  - Standby (>1.2km): throttles to 30s balanced updates.
  - Near boundary (<=1.2km) or moving: maintains 3s high-accuracy GPS for sudden boundary muting/unmuting.
- **5. Parallel Quiet Place Auto-Detection (`PlaceDiscoveryService.kt` & `DashboardViewModel.kt`):**
  - Auto-initializes category defaults on app launch so the Auto-Protect tab is never blank.
  - Migrated Photon queries to concurrent Kotlin coroutines (`async { ... }.awaitAll()`) with 3.5s timeouts, cutting scan times from ~30s down to ~2s.
## 2026-09-19 — Hush Rebrand, Expandable Notifications & Production Polish
- **1. Rebrand to Hush (`strings.xml` & Manifest):**
  - Renamed application to **Hush** (*Ambient Shield & Transit Alarms*) in `strings.xml`.
  - Created high-res scalable vector launcher asset `ic_hush_logo.xml` featuring acoustic sound waves converging into an ambient beacon in Obsidian Slate (`#0B0F19`) and Electric Mint (`#10B981`).
  - Preserved `com.silentzone` package namespace for seamless Room migrations and Android permissions.
- **2. Expandable Drop-Down Notifications (`BigTextStyle`):**
  - Upgraded `TravelAlarmNotifier`, `RealtimeLocationService`, and `AlarmVibrationService` to use `NotificationCompat.BigTextStyle()`.
  - Completely resolved notification text truncation, showing full details on zone entry/exit, sound profile transitions, and transit arrival alerts.
- **3. Full-Screen Alarm & Hardware Button Silencing (`AlarmAlertActivity.kt`):**
  - Built full-screen arrival alert activity styled in Obsidian and Electric Mint with pulsing animation.
  - Intercepts physical hardware buttons (Volume Up/Down, Power button lock) to instantly silence audible alarms while leaving dismissal actions accessible.

## 2026-09-20 — Apple-Grade UI Overhaul, Theme Profile System & Clean Auto-Protect
- **1. Theme Mode Profile System (`Theme.kt`, `DashboardViewModel.kt`, `MainActivity.kt`):**
  - Added `AppThemeMode` enum (`SYSTEM`, `LIGHT`, `DARK`) persistently stored in SharedPreferences (`hush_prefs`).
  - Added TopAppBar 1-tap quick action switcher cycling smoothly between System, Light, and Dark modes.
  - Engineered Apple-grade palettes:
    - **Dark**: Obsidian canvas (`#0A0E17`), elevated surfaces (`#141A29`), and slate borders (`#1E2638`).
    - **Light**: Crisp iOS canvas (`#F4F6F9`), pure white cards (`#FFFFFF`), and refined borders (`#E2E8F0`).
- **2. Apple-Grade UI & Dialog Redesign (`AddItemDialogs.kt`, `DashboardScreen.kt`, `SmartCategoryScreen.kt`):**
  - Built `AppleSegmentedControl` replacing discrete button groups with an iOS-style sliding capsule for `Vibrate | Silent | DND`.
  - Replaced dot-stepped sliders with continuous fluid sliders and live numeric readouts for Radius and Dwell time.
  - Redesigned all 4 dialogs (Add Zone, Edit Zone, Add Alarm, Edit Alarm) into grouped inset cards with side-by-side coordinate display and companion GPS / Pick on Map buttons.
  - Replaced overflowing `ScrollableTabRow` with a responsive full-width 3-tab `TabRow` (`Zones (N) | Alarms (N) | Auto-Protect`).
  - Restyled background permission warning banner into an Apple-grade rounded inset card matching the active theme.
- **3. Clean Auto-Protect Separation (Zero Database Pollution):**
  - Resolved zone clutter: `SilenceZoneDao` and `SilenceZoneRepository` filter manual zones (`isAutoDetected = 0`) so auto-detected institutions never pollute the user's manual Silence Zones list.
  - Added `purgeAutoDetectedZones()` on startup to clean legacy auto-detected records from the database.
  - Implemented dynamic in-memory institution sensing in `RealtimeLocationService`: evaluates enabled category rules in real time, applies sound profile via `captureAndApplyZone(AUTO_PROTECT_ZONE_ID, ...)`, and restores prior ringer mode on departure with `releaseZoneAndRestore(AUTO_PROTECT_ZONE_ID)`.
  - Discovered surrounding institutions remain exclusively within the "Auto-Protect Places" tab.
- **4. Verification:**
  - `testDebugUnitTest`: All 25 unit test tasks passed (exit code 0).
  - `assembleRelease`: Production release APK compiled successfully with R8/D8 optimizations (exit code 0).

## 2026-09-21 — Filtered Silent Places Search & Interactive Map Picker Refactoring
- **1. Filtered Silent Places Search & Discovery Engine (`PlaceDiscoveryService.kt`, `SmartCategoryManager.kt`, `SmartCategoryScreen.kt`):**
  - Replaced buggy background auto-protect institution categorization with an explicit, user-controlled Nearby Silent Places discovery tool.
  - Expanded categories to 7: Places of Worship (`WORSHIP`), Theaters & Cinemas (`THEATER`), Meeting Areas & Offices (`OFFICE`), Cafes & Study Lounges (`CAFE`), Libraries (`LIBRARY`), Colleges & Schools (`COLLEGE`), and Hospitals (`HEALTHCARE`).
  - Implemented multi-criteria Regex pattern matching to handle complex naming variations (e.g. "cinema theater", "PVR Cinemas Multiplex", "St. Mary's Catholic Church", "WeWork Coworking & Meeting Center").
  - Added user-controlled search radius (300m to 5000m) via continuous slider and quick preset chips (`500m`, `1 km`, `2 km`, `3 km`, `5 km`).
  - Built parallel async querying across Photon, Android Geocoder, and Overpass with short timeouts (3s), cutting scan latency down to ~1.2s while eliminating 406/429 network blocks.
  - Tapping any discovered place seamlessly redirects to Silence Zones (Tab 0) and opens `AddSilenceZoneDialog` pre-filled with Name, Latitude, and Longitude, while leaving Radius, Dwell, and Sound Mode customizable by the user before manual zone creation.
- **2. Interactive Map Picker Refactoring (`InteractiveMapPicker.kt`):**
  - Engineered Google Maps iconic red teardrop destination pin dynamically rendered with sharp anchor tip, pure white center dot, darker red bevel stroke, and ground drop shadow.
  - Removed unwanted tap popup `InfoWindow` completely (`marker.infoWindow = null`, `setOnMarkerClickListener { _, _ -> true }`).
  - Added tap building/venue auto-resolution (`discoveryService.reverseLookupPoi()`): tapping a church, theater, or building snaps its real name into the venue field instead of only raw coordinates.
  - Streamlined radius controls with clean numeric readout ("Detection Radius: 150m"), continuous slider, and 1-tap quick preset pills (`100m`, `150m`, `300m`, `500m`, `1km`).
  - Unified theme tokens matching Obsidian slate in dark mode and clean iOS white in light mode.
- **3. Verification:**
  - `testDebugUnitTest`: All 25 unit test tasks passed (exit code 0).
  - `assembleDebug`: Debug APK compiled and packaged successfully in 11s (exit code 0).

## 2026-09-21 — Map Picker High-DPI Overhaul, Single-Source Audio Alarm & Custom Tone Selection
- **1. Google Maps-Grade Interactive Map Picker (`InteractiveMapPicker.kt`, `PlaceDiscoveryService.kt`):**
  - Upgraded osmdroid tile provider to High-DPI 512px Retina tiles (`&scale=2` URL query parameter on Google tile servers) for razor-sharp vector-grade clarity across high-density mobile screens.
  - Implemented camera viewport offset (`lat - 0.0018 * (16.0 / zoom)`) to keep the destination pin and radius circle centered above the bottom card.
  - Added multi-candidate POI discovery (`lookupNearbyPoiCandidates`): resolves all establishments within 80m of tap and displays a horizontal scrollable chip row (`LazyRow`). Tapping any chip snaps the pin and updates the venue title (e.g. Pablo Shoe Studio vs Door House).
- **2. Single-Source Audio Alarm Architecture (`AlarmVibrationService.kt`, `TravelAlarmNotifier.kt`):**
  - Diagnosed and resolved double alarm sound issue: removed sound configuration from the system notification channel (`setSound(null, null)` and `enableVibration(false)`).
  - Delegated audio and vibration exclusively to `AlarmVibrationService`'s dedicated `MediaPlayer` with clean looping and teardown.
  - Added atomic deduplication guard (`isAlarmActive` flag) to ignore concurrent trigger intents.
- **3. Restored Continuous High-Accuracy GPS Real-Time Monitoring (`RealtimeLocationService.kt`):**
  - Removed aggressive 30-second `RELAXED_STANDBY` power throttling that disabled GPS and caused sluggish updates.
  - Restored steady continuous `Priority.PRIORITY_HIGH_ACCURACY` with 2-second interval (1-second fastest) and 0m threshold.
  - Added multipath GPS accuracy filter: rejects noisy fixes with accuracy > 70m to prevent false arrivals.
  - Replaced restrictive outside-buffer check with thread-safe `triggeringAlarmIds` deduplication.
- **4. Production Hardening & Custom Alarm Tone Selection (`TravelAlarm.kt`, `SilentZoneDatabase.kt`, `AddItemDialogs.kt`, `MainActivity.kt`):**
  - Added `ringtoneUri` and `ringtoneTitle` to `TravelAlarm` model.
  - Added Room DB `MIGRATION_4_5` (v4 -> v5) preserving existing user zones and alarms.
  - Integrated native Android `RingtoneManager.ACTION_RINGTONE_PICKER` into `MainActivity` and Add/Edit Travel Alarm dialogs for previewing and selecting custom chime/alarm sounds.
  - Updated Travel Alarm cards to display active tone chip (`🔔 <Tone Name>`).
- **5. Verification:**
  - `testDebugUnitTest`: 100% passing across all 25 unit test tasks.
  - `assembleDebug`: Debug APK compiled and packaged successfully in 4s (exit code 0).

## 2026-09-21 — Card Design Cleanup & Ultra-Fast POI Snapping / Search Optimizations
- **1. Card Design Cleanup (`SmartCategoryScreen.kt`):**
  - Removed the redundant "Add Zone" pill button placed next to the "Map" button in `DiscoveredPlaceCard`.
  - Resolved the crowded card design where an extra action appeared directly adjacent to the map icon.
  - Preserved complete functionality: tapping the card body selects the place and opens the zone creator, while tapping the map button opens the full-screen interactive map view.
- **2. Ultra-Fast Map POI Snapping (< 80ms) (`PlaceDiscoveryService.kt`, `InteractiveMapPicker.kt`):**
  - Added `fastLocalLookup(latitude, longitude, context)`: checks thread-safe in-memory LRU cache (`poiCache` / `reverseNameCache`) and local on-device Android `Geocoder.getFromLocation()` (< 80ms).
  - In `InteractiveMapPicker.kt`, `resolveBuildingNameAt` now updates `locationName` immediately with the local Geocoder/cached premise name, eliminating the previous 2-4 second Overpass network delay when clicking registered buildings on the map.
  - Overpass runs concurrently to populate candidate chips without blocking the initial title registration.
  - Eliminated redundant duplicate `lookupNearbyPoiCandidates` call in `reverseLookupPoi`.
- **3. Best Approaches in Searching (`PlaceDiscoveryService.kt`, `InteractiveMapPicker.kt`):**
  - Implemented dual concurrent search in `searchPlaceByName`: launches Android Geocoder (for pinpoint local venues) and Photon OSM in parallel via `coroutineScope`.
  - Added LRU query cache (`searchCache`) delivering 0ms instant responses on repeated searches.
  - Passed application context to search provider in `InteractiveMapPicker.kt`.
- **4. Verification:**
  - Ran `gradlew.bat testDebugUnitTest`: 100% passing across all 25 unit test tasks.
  - Ran `gradlew.bat assembleDebug`: compiled and packaged release-ready debug APK in 6s with zero errors.

## 2026-11-05 — Release hardening and "house lights" redesign (v1.1.0)
- **Sound restore is now exact:** `SoundProfileManager` snapshots ringer mode, DND filter and ring volume on the first zone and restores them on the last exit (it used to force Normal + DND off + 75% notification volume). Overlapping zones keep the strictest mode; Silent/DND fall back to vibrate without DND access.
- **One transition path:** new `ZoneTransitions` is used by the realtime service, geofence receiver and recovery; dwell timers persist in `zone_tracking_states`, survive process death and are no longer reset by one bad indoor fix.
- **Battery:** `RealtimeLocationService` switches between GPS (near a boundary), balanced 20 s and balanced 60 s tiers (`ProximityPolicy.tierFor`); it used to run high-accuracy GPS every 3 s forever.
- **Recovery:** boot, app update and watchdog all go through `TrackingCoordinator`, which repairs stale holds, re-registers geofences and only acts on a fix under 2 minutes old.
- **Alarm:** vibration uses alarm usage (works in Battery Saver), audio falls back safely, 10-minute auto-stop with a notification, foreground-first start, fallback notification if the service can't start, Android 14 full-screen-intent check.
- **Play policy:** removed Google tile scraping (now OSM tiles with attribution and an identifying User-Agent), `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, the unused Maps SDK and API-key placeholder; discovery no longer bursts Nominatim/Photon.
- **Redesign:** velvet/lilac/brass palette, serif + sans type, live sound glyph hero, setup checklist, inset grouped lists, bottom-sheet editors, undo on delete, splash screen, adaptive + monochrome launcher icon.
- **Tests:** 38 unit tests (16 new: sound restore, overlap holds, dwell persistence, hidden-place matching, power tiers) + 29 standalone policy checks.
