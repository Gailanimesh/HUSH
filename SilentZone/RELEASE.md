# Releasing Hush

## 1. Sign the build

Create an upload key once, outside the repo:

```
keytool -genkeypair -v -keystore C:\keys\hush-upload.jks -alias hush -keyalg RSA -keysize 4096 -validity 10000
```

Create `SilentZone/keystore.properties` (git-ignored):

```
storeFile=C:/keys/hush-upload.jks
storePassword=…
keyAlias=hush
keyPassword=…
```

Build the bundle Play wants:

```
gradlew bundleRelease
```

Output: `app/build/outputs/bundle/release/app-release.aab`. Without `keystore.properties` the
release build is produced unsigned (CI uses that).

Bump `versionCode` and `versionName` in `app/build.gradle.kts` for every upload.

## 2. Play Console declarations

Hush uses four permissions Play reviews by hand. Each needs a declaration in
**App content** before the release can go out.

| Permission | What to declare | Why Hush needs it |
|---|---|---|
| `ACCESS_BACKGROUND_LOCATION` | Location permissions form + a short video | Places go quiet and arrival alarms ring while the app is closed. |
| `FOREGROUND_SERVICE_LOCATION` | Foreground service form + video | Second-level response at a place's edge and on the way to a stop. The status notification is always visible. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Foreground service form | The arrival alarm keeps ringing until the user stops it (no other service type fits). |
| `USE_FULL_SCREEN_INTENT` | Full-screen intent form, category "Alarm" | The arrival alarm shows over the lock screen. |

The video should show: saving a place, the "Allow all the time" prompt, the status
notification, and an arrival alarm going off.

The data safety form: location is collected, stays on the device, is not shared. Nearby
search sends an approximate position to OpenStreetMap services (Overpass, Photon).

## 3. Map tiles

The map picker uses OpenStreetMap's standard tiles and identifies itself with
`Hush/<version> (+https://github.com/Gailanimesh/personal-projects)` as the
[OSM tile policy](https://operations.osmfoundation.org/policies/tiles/) requires.
That policy suits light use. If Hush grows past a few thousand daily users, switch
`TileSourceFactory.MAPNIK` in `InteractiveMapPicker.kt` to a keyed provider
(MapTiler, Stadia, Thunderforest) and keep the attribution overlay.

## 4. Before each upload

```
gradlew clean testDebugUnitTest lintDebug bundleRelease
```

Then install the release build on a real phone and check:

- [ ] Save a place where you are now: the phone goes quiet within a few seconds.
- [ ] Walk out of it: the ringer returns to what it was before (vibrate stays vibrate).
- [ ] Reboot inside a place: the state is correct after unlock.
- [ ] Start a trip with the destination 300 m away and walk there: the alarm fills the lock screen.
- [ ] Battery Saver on, vibration-only trip: it still vibrates.
- [ ] Turn location off: the setup card asks to turn it back on.
