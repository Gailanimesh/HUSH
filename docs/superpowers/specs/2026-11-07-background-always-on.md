# Keep Hush running in the background

Date: 2026-11-07. Branch: `fix/background-always-on`, from `main` (fd0986d).

## The bug

The user turned on a place and a trip alarm, closed Hush and travelled. Neither fired. When they opened Hush, the event fired at once.

### Root cause (reproduced on the Android 17 emulator)

1. Hush's live tracker is a foreground location service, `RealtimeLocationService`. While it runs, zones and alarms work with the app closed.
2. Android kills that process sometimes:
   - under memory pressure;
   - Realme/ColorOS, and other vendors, kill it far more often with their own battery managers.
3. After the kill, Android restarts the sticky service, and then refuses to let it become a foreground service again. Logcat:
   - `Background started FGS: Disallowed … code:DENIED`
   - `Service.startForeground() not allowed`
   - Hush logs `Could not enter foreground` and stops itself.
4. None of Hush's other recovery paths is allowed to start the service from the background on Android 12+ either:
   - the watchdog uses an inexact alarm, which is not an exemption;
   - geofence events apply transitions but never restart the tracker.
5. Nothing tracks again until the user opens Hush. Then the screen restarts the tracker, which takes a fix and fires the overdue event. That is the "it triggers when I open the app" symptom.

### Verified fix

The battery-optimisation exemption ("Unrestricted" battery use) is one of Android's exemptions.

With it on and nothing else changed:
- the same kill restarted the tracker in 4 s;
- location kept flowing (types=location, isForeground=true);
- the trip alarm rang in the background.

Realme also needs its own per-app switches. No app can set those for the user.

### Evidence from the user's Realme

The phone is an RMX3392 on Android 13 with realme UI 4.0.

- Hush already had Android's battery exemption.
- `dumpsys activity exit-info` showed the process force-stopped "from pid 5605" while its foreground location service was running (importance 125).
- In App info → Battery usage, "Allow background activity" and "Allow auto-launch" were both **Off**. With them off, realme UI's own manager (`com.oplus.athena`, `com.oplus.battery`) stops the app.
- A force stop also cancels alarms and geofences, and blocks broadcasts until the user opens the app. That is why nothing could bring Hush back.

## What changes

### 1. Stay alive: setup steps

All three steps below are in the setup card.

- **Keep Hush running** (now *required*). This uses the system's one-tap "Let app always run in background?" dialog, via `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. If that dialog is unavailable, it falls back to the battery-optimisation list.
  - Play policy allows this request when Doze or standby breaks the app's core function. Hush is a location-triggered automation and alarm app, which fits the "task automation" case.
- **Battery use is Restricted** (*required*, only when `ActivityManager.isBackgroundRestricted()`). Opens App info so the user can choose Unrestricted.
- **Phone-maker step** (*required*, only on vendors known to kill apps):
  - Realme, Oppo and OnePlus; Xiaomi, Redmi and POCO; Vivo and iQOO; Huawei and Honor; Samsung.
  - It gives brand-specific instructions and opens that vendor's auto-start screen when one resolves and is exported, otherwise App info.
  - It counts as done once the user has opened it. It comes back if Hush later finds it was stopped.

### 2. Come back: every recovery path Android allows

- **Watchdog:** every 15 min. Uses `setExactAndAllowWhileIdle` when exact alarms are allowed, which is itself an exemption to start the tracker. Otherwise uses `setAndAllowWhileIdle`, which works once the battery exemption is granted. Adds `SCHEDULE_EXACT_ALARM`, granted by default on Android 12–13 and user-granted on 14+.
  - The exemption only lasts seconds, so recovery (watchdog, boot, update) now starts the tracker *first*. The one-shot recovery fix is taken only when the tracker could not start.
- **Geofence events restart the tracker.** A geofence transition is an exemption. Every zone or alarm geofence event now also ensures the tracker runs.
  - If the tracker is alive, a Play EXIT from a quiet place is not applied, because Play's exits are often false indoors. Instead the tracker switches to GPS and confirms the exit itself.
  - If no precise fix arrives within 4 min (underground, in a vehicle), Play's exit is trusted after all.
  - Other events do not wake GPS. While the tracker runs, the watchdog does not re-add geofences, which would only trigger initial events.
- **Leash geofence:** a 300 m EXIT geofence around the user's last fix. If the tracker dies and the user moves away, Google Play services wakes Hush, which restarts the tracker and re-centres the leash.
  - The tracker re-centres it after moving more than 250 m, at most once every 2 min.
  - It is removed when nothing is being watched.
- **Interrupted detection:** on opening, Hush asks Android whether the tracker service is running. If tracking was wanted, Hush may run in the background, the tracker is not running, and the phone was not rebooted or the app updated in the last 5 min, Hush knows it was stopped. It re-shows the phone-maker step, worded as "your phone stopped Hush".
- **Open-app fix:** opening Hush no longer stops and restarts a healthy tracker. The screen used to sync on its empty placeholder lists before Room loaded.

### 3. Battery: techniques that suit Hush

Hush watches a handful of circles, from 100 m to 2 km, and must react within seconds of a crossing. GPS is only worth paying for while the user is moving near a boundary.

- **Kept:** distance tiers.
  - NEAR is GPS every 4 s.
  - MID is Wi-Fi/cell every 20 s.
  - FAR is Wi-Fi/cell every 60 s.
  - Speed widens the near band.
  - Geofences stay underneath as the low-power backstop.
- **New REST tier when stationary.** This is the big saving: before, sitting inside or near a place kept GPS on every 4 s for hours.
  - **When it starts:**
    - Fixes of 100 m accuracy or better confirm that the user has stayed within max(30 m, accuracy) of one spot for 3 min, with speed under 0.6 m/s. Vaguer fixes neither prove stillness nor end it.
    - No change is due: no place or trip is in its uncertain band, and none is on a side not yet acted on (inside but not quiet, quiet but outside, or a trip destination reached).
  - **What it requests:** Wi-Fi/cell every 120 s when the phone has a significant-motion sensor and no trip is armed, otherwise every 60 s.
  - **Waking up:**
    - The significant-motion trigger sensor (no permission, near-zero power) wakes the tracker back to GPS the moment the user starts moving.
    - Displacement in the Wi-Fi/cell fixes is the fallback.
    - A rolling check, once a minute, abandons rest when no fix at all has arrived for 5 min. Android often hands over a cached fix when a request starts, so "a fix since rest began" proves nothing.
- **No FAR batching.** Wi-Fi/cell fixes usually carry no speed, so batched delivery could let a train skip the MID tier and pass a trip destination.

## Not doing

- **Activity Recognition.** It needs another runtime permission. Significant motion covers the same need.
- **An FCM keep-alive.** Hush has no server.
- **Tracking with nothing enabled.** There is nothing to watch, so the tracker stays off. "24/7" means "whenever any place or trip is on".

## Tests

- **Unit tests:**
  - the stationary rule and the REST tier choice;
  - vendor detection;
  - the interrupted-detection decision;
  - setup-step order and which steps are required.
- **Emulator (API 37, then 30 and 28):**
  - kill under each setup state;
  - geofence and leash restart;
  - REST entry and exit, checked with `dumpsys location`;
  - the watchdog's exact-alarm path.
- **Realme:**
  - `dumpsys activity exit-info` before and after;
  - a real trip with the app closed.
