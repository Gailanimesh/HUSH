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

The data safety form: location is collected. Saved places stay on the device. The map and
place search send positions to the services that answer them:

- With an Ola key, Ola Maps (`api.olamaps.io`) receives the map centre, the pin position and
  the Nearby search location. Map tiles and styles also come from Ola. Search suggestions go to
  Photon as well, with the map centre.
- Without a key, or when Ola fails, Photon (`photon.komoot.io`) receives those positions, and
  Overpass the Nearby search location when Photon can't answer. Map tiles come from OpenFreeMap
  (with a key, only when Ola's style fails to load).
- Ola and Photon get coordinates at full precision. Overpass gets them rounded to 4 decimal
  places (about 11 m).
- Whether Ola and Photon count as "sharing" or as service providers on Play's form is the
  owner's call.

## 3. Map and place search

The map uses MapLibre. With an Ola key it uses Ola's styles, and switches to OpenFreeMap by itself when Ola's style fails to load. Without a key it uses OpenFreeMap's vector styles. The attribution opens from the map's (i) button, which must stay visible; on OpenFreeMap it reads "OpenFreeMap © OpenMapTiles, data © OpenStreetMap contributors".

Place search uses Ola Maps when a key is set, and asks Photon alongside it for suggestions. Without a key, or when Ola answers 401, 403, 429 or a server error, it uses OpenStreetMap's Photon service, with Overpass as the backup for nearby places when Photon is down or rate-limited. Requests identify the app with its own User-Agent (`Hush/<version> (Android; +https://github.com/Gailanimesh/personal-projects)`).

MapLibre declares OpenGL ES 3.0 as required, so Play only offers the app to devices that have it. It also adds `ACCESS_WIFI_STATE` and `ACCESS_NETWORK_STATE` to the merged manifest.

### Ola Maps key (optional)

1. Sign up at maps.olakrutrim.com and create an API key.
2. Put `OLA_MAPS_API_KEY=<key>` in `SilentZone/local.properties` (git-ignored).
3. Rebuild.

Ola's free allowance is 100,000 calls per API per month (at the time of writing). The app works without the key and uses the free services above.

The key is compiled into the APK, so anyone with the APK can extract it, and every install draws on the key's one allowance. Map tile and style requests may be metered too; check Ola's pricing page for each API's allowance.

- Use a key made only for this app.
- Apply whatever restrictions or usage alerts the Ola console offers.
- Revoke a key that leaks. That is safe: Ola's 401, 403 and 429 answers send search to the free services, and a style that fails to load switches the map to OpenFreeMap.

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
- [ ] Open the place picker: streets and names show. Search "st mary", then run Nearby. Check
      this once with the Ola key and once with a build without it.
