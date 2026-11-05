# Map and places: design

Date: 2026-11-05
Status: approved in conversation, awaiting written-spec review
App: Hush (`SilentZone/`)

## 1. Goal

Make the location picker map and the Nearby search good enough that a user in India can:

- recognise where they are on the map (streets, buildings, shop and venue names), in light and dark themes;
- pick a place precisely by tapping a business on the map, by typing its name, or by moving the map under a fixed pin;
- find the quiet places that really are around them (churches, temples, mosques, cinemas, libraries, offices, colleges, hospitals, cafés) without roads, junk or wrong categories.

### What the user reported

- The map is "very bad": too little detail, hard to understand the location.
- Nearby search misses places they know are nearby.
- Nearby search shows wrong or junk results.
- Typing a place name on the map finds the wrong place or nothing.
- Wanted features: tap a business on the map, suggestions as you type, satellite toggle.
- Google Maps Platform is not an option: the user could not get a key because billing setup failed.

### Assumptions (not stated by the user)

- Most use is in India (the code defaulted to Bangalore; place names in Malayalam appear in data).
- The goal is picking places, not navigation or routing.

## 2. Causes in the current code

| Problem | Cause |
|---|---|
| Blurry, unreadable map | osmdroid with 256 px OpenStreetMap raster tiles; dark mode inverts tile colours. |
| Few names on the map | OSM standard raster style shows few POI labels at street zoom; thin coverage in Indian cities. |
| Nearby misses places | One combined Overpass query with a 5 s read timeout, `out ... 120` cap in arbitrary order, and results dropped when the keyword regex does not match. |
| Nearby junk / wrong category | Category assigned by keyword regex over names (`PlaceDiscoveryService.classifyPlace`), not by place type. |
| Typing finds wrong place | Search runs only on submit, results are not biased to the user's area, and older lookups can overwrite newer ones. |
| Search refuses indoors | Requires a fix with ≤ 100 m accuracy under 2 minutes old. |

## 3. Decisions

1. **Map engine: MapLibre Native for Android**, replacing osmdroid. Vector maps render sharp text at any zoom and support real dark styles.
2. **Places and search: Ola Maps (Krutrim)** when an API key is configured, with **OpenStreetMap (Overpass + Photon)** as automatic fallback. Google was ruled out (billing). TomTom was considered and rejected for weaker Indian POI data.
3. **Map styles:** Ola's vector styles when a key is configured, otherwise OpenFreeMap (free, no key).
4. **Categories come from provider place types**, never from name keywords.
5. **The picker uses a fixed centre pin** with the map moving underneath.
6. **No key in git.** The Ola key lives in `local.properties` as `OLA_MAPS_API_KEY` and reaches code through `BuildConfig.OLA_MAPS_API_KEY`. A missing key is a supported configuration, not an error.

## 4. Architecture

```
ui/map/LocationPicker.kt  ──uses──▶  ui/map/HushMap.kt (MapLibre in AndroidView)
        │                                     │
        └──────uses──────▶ places/PlacesRepository ──▶ PlacesProvider (interface)
                                                   ├── OlaPlacesProvider
                                                   └── OsmPlacesProvider
ui/dashboard (Nearby tab) ──uses──▶ places/PlacesRepository
places/PlaceCategories.kt   (type → Hush category tables, both providers)
places/MapStyles.kt         (style URLs per provider and theme)
```

### 4.1 `PlacesProvider`

```kotlin
interface PlacesProvider {
    val id: String                       // "ola" or "osm", for attribution and logs
    suspend fun nearby(center: LatLng, radiusMeters: Int, category: String): List<Place>
    suspend fun suggest(query: String, near: LatLng?): List<Suggestion>
    suspend fun resolve(suggestion: Suggestion): Place?
    suspend fun placeAt(point: LatLng): Place?   // reverse lookup for the pin
}

data class Place(
    val id: String,            // provider-prefixed: "ola:…" / "osm:node/123"
    val name: String,
    val category: String?,     // Hush CategoryRule key, null if none applies
    val typeLabel: String,     // human label, e.g. "Hindu temple"
    val area: String?,         // locality / neighbourhood line
    val latitude: Double,
    val longitude: Double
)

data class Suggestion(
    val id: String,
    val primary: String,       // place name
    val secondary: String?,    // area / address line
    val latitude: Double?,     // present when the provider returns it
    val longitude: Double?
)
```

All functions throw `PlacesException(kind)` with `kind` ∈ {`OFFLINE`, `QUOTA`, `UNAVAILABLE`} on failure and never swallow `CancellationException`.

### 4.2 `PlacesRepository`

- Chooses `OlaPlacesProvider` when `BuildConfig.OLA_MAPS_API_KEY` is not blank, else `OsmPlacesProvider`.
- For each call, if Ola throws `QUOTA` or `UNAVAILABLE`, repeats that call on `OsmPlacesProvider`. `OFFLINE` is not retried (both would fail).
- Exposes `nearby(center, radius, categories): Flow<List<Place>>`. It launches one request per category in parallel (at most 3 in flight for Ola, 2 for OSM because Overpass allows two concurrent queries per client), merges results as each completes, removes duplicates (same `id`, or same normalised name within 40 m), sorts by distance, caps at 60, and emits after each category finishes.
- Filters out places hidden by `DeletedPlacesStore`.

### 4.3 `OlaPlacesProvider`

- Base `https://api.olamaps.io`, key sent as the `api_key` query parameter, plus an `X-Request-Id` UUID header per request.
- Uses Places v1: autocomplete (`input`, `location`), nearby search (`location`, `types`, `radius`), place details (`place_id`), reverse geocode for `placeAt`.
- Bounded timeouts: connect 5 s, read 10 s. HTTP 429 → `QUOTA`; 5xx or malformed body → `UNAVAILABLE`; no network → `OFFLINE`.
- Verified during implementation with a real key: exact paths, the accepted `types` values, response field names, and style names. These are confined to this class and `MapStyles`; nothing else depends on them.

### 4.4 `OsmPlacesProvider`

- `nearby`: one Overpass query per category, built from the OSM tag list in `PlaceCategories`, `[timeout:25]`, `out center tags;` with no element cap, read timeout 30 s, two mirrors. Elements without a `name` are dropped; category comes from tags only.
- `suggest`: Photon `/api` with `lat`/`lon` bias and `limit=8`.
- `resolve`: suggestions already carry coordinates; returns them as a `Place`.
- `placeAt`: Photon `/reverse`.
- Sends the existing identifying `User-Agent`.

### 4.5 `PlaceCategories`

One table per provider mapping place types to Hush categories (`CategoryRule.CATEGORY_*`) and to a readable `typeLabel`. Starting OSM table:

| Hush category | OSM tags |
|---|---|
| WORSHIP | `amenity=place_of_worship` |
| THEATER | `amenity=cinema`, `amenity=theatre` |
| LIBRARY | `amenity=library` |
| OFFICE | `office=*`, `amenity=coworking_space`, `amenity=conference_centre` |
| COLLEGE | `amenity=college`, `amenity=university`, `amenity=school` |
| HEALTHCARE | `amenity=hospital`, `amenity=clinic`, `amenity=doctors` |
| CAFE | `amenity=cafe` |

`building=*` matches and name keywords are no longer used. The Ola table is filled from Ola's type list during implementation, mirroring these categories.

### 4.6 `MapStyles`

| Provider | Light | Dark |
|---|---|---|
| Ola | Ola light vector style | Ola dark vector style |
| No key | OpenFreeMap `liberty` | OpenFreeMap dark style |

If the Ola style fails to load (MapLibre reports a style load failure: bad key, quota, outage), the map switches to the matching OpenFreeMap style for the rest of the session, so the picker never shows a blank map.

If a dark style is not offered by a provider, the light style is used with runtime colour overrides (background, water, land, roads, labels) applied through MapLibre layer properties to match the Hush dark palette. Colour inversion is never used.

Satellite: shown only if Ola offers a satellite or hybrid style. Without one, the satellite button is hidden. No unlicensed imagery source is used.

Attribution: the map shows the provider's required attribution (Ola / © OpenStreetMap contributors / OpenFreeMap) via MapLibre's attribution control.

### 4.7 `HushMap`

A Compose wrapper around MapLibre's `MapView` with lifecycle forwarding. Inputs: style URL, camera target, radius circle (centre + metres), whether to show the user's location. Outputs: camera idle (new centre), tap on a POI label (name + coordinates from `queryRenderedFeatures` on the style's POI layers). Draws the radius as a GeoJSON fill + outline in the Hush accent colour.

### 4.8 `LocationPicker`

Full-screen picker used by both the place editor and the trip editor. Replaces `InteractiveMapPickerDialog`.

- **Layout:** search field at top with a suggestion list below it; map with a fixed centre pin, radius circle and user dot; satellite button (when available) and my-location button; bottom card with place name, type and area, radius slider, and "Use this place".
- **Fixed pin:** when the camera stops, `placeAt(centre)` runs (debounced 400 ms; a newer request cancels the older) and fills the bottom card.
- **Tap a business:** the tapped POI label's name and coordinates are applied immediately and the camera animates there; `placeAt` then fills the type and area.
- **Typing:** `suggest` runs 300 ms after the last keystroke, biased to the map centre; a newer query cancels the older. Each row shows name, area and distance. Choosing one calls `resolve` and moves the camera.
- **Radius:** the circle redraws live; the camera fits the circle when the radius changes or a place is chosen.
- **Opening state:** saved coordinates when editing; current location when adding; otherwise a country-level view. "Use this place" is disabled until a location is chosen. There is no hard-coded city fallback.
- **Result:** `(name, latitude, longitude, radiusMeters)`, the same contract the editors use today.

## 5. Nearby tab changes

- Uses `PlacesRepository.nearby` and renders results as they stream in, with a small progress line until all categories finish.
- Location rule for search: a fix with accuracy ≤ 300 m and age ≤ 5 minutes. Without one: "Turn on location, or search a place by name."
- Messages: offline → "Search needs internet. Check your connection and try again."; nothing found → suggest a wider distance or more kinds of place. Ola quota or outage is handled silently by the fallback.
- Each result row shows `typeLabel` and distance, for example "Hindu temple, 350 m away".

## 6. Removed

- `org.osmdroid:osmdroid-android` dependency and its configuration in `SilentZoneApp`.
- `data/places/PlaceDiscoveryService.kt` (≈1,300 lines) and its regex classification.
- `ui/map/InteractiveMapPicker.kt` (≈1,350 lines).
- `SmartCategoryManager.discoverPlaces` (replaced by `PlacesRepository`); `defaultsFor` stays.

## 7. Configuration

- `local.properties`: `OLA_MAPS_API_KEY=<key>` (git-ignored already).
- `app/build.gradle.kts`: `buildConfigField("String", "OLA_MAPS_API_KEY", …)` read from `local.properties`, empty string if absent.
- `RELEASE.md`: how to get the Ola key, where to put it, Ola's free allowance (100,000 calls per API per month at the time of writing), and that the app works without it.
- New dependency: `org.maplibre.gl:android-sdk` (current stable at implementation time).

## 8. Testing

Unit tests (JVM / Robolectric):

- Ola response parsing for autocomplete, nearby, details and reverse geocode, using saved real responses as fixtures.
- Overpass and Photon parsing with saved fixtures, including unnamed elements and elements without coordinates.
- `PlaceCategories`: every Hush category maps from at least one type per provider; unknown types map to `null`.
- `PlacesRepository`: duplicate removal, distance sort, cap, streaming emissions, Ola `QUOTA`/`UNAVAILABLE` → OSM fallback, `OFFLINE` not retried, cancellation propagates.
- Request building: Overpass query per category contains the expected tags and radius; Ola URLs contain `location`, `radius`, `types`.

Manual checks on the emulator (with and without an Ola key):

- Map is sharp and readable in light and dark themes; no inverted colours.
- Typing "St Mary" near Bangalore shows St. Mary's Basilica first.
- Tapping a temple label on the map fills its real name.
- Nearby search around a known Bangalore location returns temples/churches/cinemas with correct categories and no roads.
- With the key removed, everything works on the free fallback.

## 9. Success criteria

- No inverted-colour map in any theme; place names visible at street zoom.
- Nearby results contain no roads or unnamed items, and every result's category comes from its place type.
- A newer search or pin move can never be overwritten by an older response.
- The app builds and runs with no Ola key.
- All existing tests still pass; new tests listed in section 8 pass.

## 10. Out of scope

- Routing, navigation, traffic.
- Offline map downloads.
- Showing Nearby results as pins on the map (not requested).
- Google Maps Platform.
