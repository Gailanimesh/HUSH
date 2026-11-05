# Map and Places Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace Hush's osmdroid map and regex-based place discovery with a MapLibre vector map, a fixed-pin location picker, and place search backed by Ola Maps with an automatic OpenStreetMap fallback.

**Architecture:** A `PlacesProvider` interface has two implementations (`OlaPlacesProvider`, `OsmPlacesProvider`) behind a `PlacesRepository` that picks Ola when a key is configured, falls back per call, and streams merged Nearby results. Network access goes through a tiny `HttpClient` interface so providers are unit-testable with fakes. The UI gets a MapLibre wrapper (`HushMap`) and a `LocationPicker` screen driven by a testable `LocationPickerState`.

**Tech Stack:** Kotlin, Jetpack Compose (BOM 2024.12.01), MapLibre Native Android `org.maplibre.gl:android-sdk:11.8.0`, kotlinx-coroutines 1.9, org.json, Robolectric 4.14 + kotlinx-coroutines-test for tests.

**Spec:** `docs/superpowers/specs/2026-11-05-map-and-places-design.md`

## Global Constraints

- All new data-layer code lives in package `com.silentzone.data.places`; new UI in `com.silentzone.ui.map`.
- The spec's `LatLng` is named `GeoPoint(latitude: Double, longitude: Double)` here, to avoid clashing with MapLibre's `LatLng` in UI files.
- Ola key: `OLA_MAPS_API_KEY` in `SilentZone/local.properties` → `BuildConfig.OLA_MAPS_API_KEY` (empty string when absent). Never committed; no key in fixtures.
- Ola base URL `https://api.olamaps.io`; key as `api_key` query parameter; an `X-Request-Id` UUID header on every request.
- Ola timeouts: connect 5 s, read 10 s. Overpass: `[timeout:25]`, read timeout 30 s, two mirrors. Photon `limit=8`.
- Error mapping: no network → `OFFLINE`; HTTP 429 → `QUOTA`; HTTP 401/403/5xx, malformed body, Overpass `remark` with zero elements → `UNAVAILABLE`.
- Repository fallback: Ola `QUOTA`/`UNAVAILABLE` → retry the same call on OSM; `OFFLINE` is not retried. `CancellationException` is always rethrown.
- Nearby: one request per category; at most 3 in flight for Ola, 2 for OSM; dedupe by same `id` or same normalised name within 40 m; sort by distance; cap 60; emit after each category.
- Nearby search location rule: accuracy ≤ 300 m and age ≤ 5 minutes.
- Picker: reverse lookup 400 ms after the camera stops; suggestions 300 ms after the last keystroke; a newer request cancels the older.
- Map: never invert tile colours. Satellite button only when the provider offers a satellite style. Attribution always visible.
- User-facing copy is sentence case, plain verbs, no exclamation marks; errors say what happened and what to do.
- Every task ends with `.\build-check.ps1 -Tasks "testDebugUnitTest"` passing (run in a Terminal tab from `SilentZone/`; the sandboxed Bash tool cannot start Gradle).

## Review Focus

1. **Ola key present but wrong or revoked (HTTP 401/403):** search must fall back to OSM, not show an error. Pinned in Task 3 (`invalidKeyIsUnavailable`) and Task 4 (`olaUnavailableFallsBackToOsm`).
2. **Overpass answers HTTP 200 with a `remark` (server-side timeout) and no elements:** must try the next mirror, not report "nothing found". Pinned in Task 2 (`remarkWithoutElementsTriesNextMirror`).
3. **Query cleared or one character long:** no network request, suggestions list empty. Pinned in Task 7 (`blankOrShortQueryClearsSuggestions`).
4. **Old reverse lookup finishing after the user moved the map again:** must not overwrite the card. Pinned in Task 7 (`staleReverseLookupIsDropped`).
5. **Places with no name or a non-Latin name:** unnamed dropped, non-Latin kept intact. Pinned in Task 2 (`unnamedElementsDroppedAndUnicodeKept`) and Task 3 (`olaKeepsUnicodeNames`).

---

## File Structure

| File | Responsibility |
|---|---|
| `data/places/PlacesModels.kt` | `GeoPoint`, `Place`, `Suggestion`, `PlacesException` + `Kind` |
| `data/places/HttpClient.kt` | `HttpClient` interface, `HttpResponse`, `UrlConnectionHttpClient` (maps IO errors to `PlacesException`) |
| `data/places/PlaceCategories.kt` | OSM tag and Ola type → Hush category + type label tables |
| `data/places/PlacesProvider.kt` | the interface |
| `data/places/OsmPlacesProvider.kt` | Overpass nearby, Photon suggest/reverse |
| `data/places/OlaPlacesProvider.kt` | Ola Places v1 calls and parsing |
| `data/places/PlacesRepository.kt` | provider choice, fallback, Nearby merge/stream |
| `ui/map/MapStyles.kt` | style URLs per provider/theme, satellite availability, dark overrides |
| `ui/map/HushMap.kt` | MapLibre `MapView` in Compose: camera, radius circle, POI taps, user dot, style fallback |
| `ui/map/LocationPickerState.kt` | picker logic: debounced suggest/reverse, cancellation, chosen place, radius |
| `ui/map/LocationPicker.kt` | picker screen UI |
| Removed | `data/places/PlaceDiscoveryService.kt`, `ui/map/InteractiveMapPicker.kt`, osmdroid |

Test fixtures go in `app/src/test/resources/places/` and are loaded with `javaClass.getResource("/places/<name>").readText()`.

---

### Task 1: Models, HTTP seam and category tables

**Files:**
- Create: `app/src/main/java/com/silentzone/data/places/PlacesModels.kt`, `HttpClient.kt`, `PlaceCategories.kt`, `PlacesProvider.kt`
- Test: `app/src/test/java/com/silentzone/places/PlaceCategoriesTest.kt`

**Interfaces:**
- Produces:
  - `data class GeoPoint(val latitude: Double, val longitude: Double)`
  - `data class Place(val id: String, val name: String, val category: String?, val typeLabel: String, val area: String?, val latitude: Double, val longitude: Double, val distanceMeters: Int = 0)`
  - `data class Suggestion(val id: String, val primary: String, val secondary: String?, val latitude: Double?, val longitude: Double?)`
  - `class PlacesException(val kind: Kind, message: String? = null, cause: Throwable? = null) : Exception(message, cause)` with `enum class Kind { OFFLINE, QUOTA, UNAVAILABLE }`
  - `data class HttpResponse(val code: Int, val body: String)`
  - `interface HttpClient { suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse; suspend fun postForm(url: String, form: Map<String, String>, headers: Map<String, String> = emptyMap()): HttpResponse }`
  - `class UrlConnectionHttpClient(connectTimeoutMs: Int, readTimeoutMs: Int, userAgent: String) : HttpClient` — runs on `Dispatchers.IO`; `UnknownHostException`/`ConnectException`/`SocketTimeoutException` on connect → `PlacesException(OFFLINE)`; read timeout → `PlacesException(UNAVAILABLE)`; returns non-2xx codes as `HttpResponse` (callers map them).
  - `object PlaceCategories { data class Match(val category: String, val typeLabel: String); fun fromOsmTags(tags: Map<String, String>): Match?; fun fromOlaTypes(types: List<String>): Match?; fun osmSelectors(category: String): List<String>; fun olaTypes(category: String): List<String> }`
  - `interface PlacesProvider` exactly as spec §4.1 with `GeoPoint` in place of `LatLng`.

- [ ] **Step 1: Write the failing test** `PlaceCategoriesTest`:
  - `everyHushCategoryHasOsmSelectorsAndOlaTypes`: for each of `CategoryRule.CATEGORY_WORSHIP, THEATER, LIBRARY, OFFICE, COLLEGE, HEALTHCARE, CAFE`, `osmSelectors(it)` and `olaTypes(it)` are non-empty.
  - `osmTagsMapToCategories`: `fromOsmTags(mapOf("amenity" to "place_of_worship", "religion" to "hindu"))` → `Match(WORSHIP, "Hindu temple")`; `religion=christian` → `"Church"`; `religion=muslim` → `"Mosque"`; `amenity=cinema` → `Match(THEATER, "Cinema")`; `office=company` → `Match(OFFICE, "Office")`; `amenity=cafe` → `Match(CAFE, "Café")`.
  - `roadsAndUnknownTagsMapToNull`: `fromOsmTags(mapOf("highway" to "residential"))` and `fromOsmTags(mapOf("building" to "church"))` → `null` (building tags are no longer used).
  - `olaTypesMapToCategories`: `fromOlaTypes(listOf("point_of_interest", "hindu_temple"))` → `Match(WORSHIP, "Hindu temple")`; `listOf("movie_theater")` → `THEATER`; `listOf("route")` → `null`.

- [ ] **Step 2: Run** `.\build-check.ps1 -Tasks "testDebugUnitTest"` — expected: compile failure (unresolved `PlaceCategories`).

- [ ] **Step 3: Implement the four files.** OSM selectors (Overpass filter strings, used with `(around:R,lat,lon)`): WORSHIP `["amenity"="place_of_worship"]`; THEATER `["amenity"~"^(cinema|theatre)$"]`; LIBRARY `["amenity"="library"]`; OFFICE `["office"]`, `["amenity"~"^(coworking_space|conference_centre)$"]`; COLLEGE `["amenity"~"^(college|university|school)$"]`; HEALTHCARE `["amenity"~"^(hospital|clinic|doctors)$"]`; CAFE `["amenity"="cafe"]`. Worship labels by `religion`: hindu → Hindu temple, christian → Church, muslim → Mosque, sikh → Gurdwara, buddhist → Buddhist temple, jain → Jain temple, else Place of worship. Initial Ola types (adjusted in Task 3 against live responses): WORSHIP `place_of_worship, hindu_temple, church, mosque, synagogue`; THEATER `movie_theater`; LIBRARY `library`; OFFICE `corporate_office, coworking_space`; COLLEGE `university, school, secondary_school`; HEALTHCARE `hospital, doctor`; CAFE `cafe`.

- [ ] **Step 4: Run** the tests — expected: `PlaceCategoriesTest` passes, all existing tests still pass.

- [ ] **Step 5: Commit** — `git commit -m "Add place models, HTTP seam and category tables"`

---

### Task 2: OpenStreetMap provider

**Files:**
- Create: `app/src/main/java/com/silentzone/data/places/OsmPlacesProvider.kt`
- Test: `app/src/test/java/com/silentzone/places/OsmPlacesProviderTest.kt`, fixtures `overpass_worship.json`, `overpass_remark.json`, `photon_search.json`, `photon_reverse.json`

**Interfaces:**
- Consumes: Task 1 models, `HttpClient`, `PlaceCategories.osmSelectors/fromOsmTags`.
- Produces: `class OsmPlacesProvider(http: HttpClient, overpassMirrors: List<String> = listOf("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter"), photonBase: String = "https://photon.komoot.io") : PlacesProvider` with `id = "osm"`.

- [ ] **Step 1: Capture fixtures.** From a desktop shell, save real responses (no keys involved): an Overpass query for WORSHIP within 1500 m of `12.9716,77.5946`; a Photon `/api?q=st%20mary&lat=12.9716&lon=77.5946&limit=8`; a Photon `/reverse?lat=12.9837&lon=77.6046`. Hand-write `overpass_remark.json` as `{"elements":[],"remark":"runtime error: Query timed out"}`. Add one element with no `name` and one with a Kannada `name` to `overpass_worship.json` if the capture lacks them.

- [ ] **Step 2: Write the failing tests** (Robolectric runner, `@Config(sdk = [28])`, fake `HttpClient` returning fixture bodies and recording URLs/forms):
  - `nearbyBuildsOneQueryWithCategoryTagsAndRadius`: after `nearby(GeoPoint(12.9716, 77.5946), 1500, WORSHIP)`, the posted `data` form contains `[timeout:25]`, `["amenity"="place_of_worship"](around:1500,12.9716,77.5946)` and `out center tags;`, and contains no numeric `out` limit.
  - `unnamedElementsDroppedAndUnicodeKept`: results contain no blank names and contain the Kannada name byte-for-byte.
  - `resultsCarryCategoryAndTypeLabelFromTags`: every result has `category == WORSHIP`; a `religion=hindu` element has `typeLabel == "Hindu temple"`; ids look like `osm:node/123` / `osm:way/456`.
  - `remarkWithoutElementsTriesNextMirror`: first mirror returns `overpass_remark.json`, second returns `overpass_worship.json` → results come from the second.
  - `allMirrorsFailingThrowsUnavailable`: both return 504 → `PlacesException(UNAVAILABLE)`.
  - `suggestBiasesToNearAndParsesPhoton`: request URL contains `lat=12.9716&lon=77.5946&limit=8`; first suggestion has non-null coordinates and a `secondary` built from city/district.
  - `suggestSkipsNetworkForShortQuery`: `suggest("a", null)` returns empty and makes no request.
  - `placeAtUsesPhotonReverse`: returns a `Place` named from the fixture.

- [ ] **Step 3: Run** tests — expected FAIL (unresolved `OsmPlacesProvider`).

- [ ] **Step 4: Implement `OsmPlacesProvider`.** Overpass via `postForm(mirror, mapOf("data" to query))`; a 2xx body whose `elements` is empty and which has a `remark` counts as a failure for that mirror. Area line for Overpass results: `addr:suburb` → `addr:city` → null. Photon parsing: `properties.name` (skip if blank), `secondary` = first non-blank of `district`, `city`, `state` joined with ", ". `resolve` returns the suggestion's coordinates as a `Place` with `category = null`, `typeLabel` from Photon `osm_value` humanised.

- [ ] **Step 5: Run** tests — expected PASS.

- [ ] **Step 6: Commit** — `git commit -m "Add OpenStreetMap places provider"`

---

### Task 3: Ola provider (needs a key)

**Files:**
- Modify: `app/build.gradle.kts` (read `OLA_MAPS_API_KEY` from `local.properties` into `buildConfigField("String", "OLA_MAPS_API_KEY", "\"…\"")`, empty when absent)
- Create: `app/src/main/java/com/silentzone/data/places/OlaPlacesProvider.kt`
- Modify: `PlaceCategories.kt` Ola table if live data differs
- Test: `app/src/test/java/com/silentzone/places/OlaPlacesProviderTest.kt`, fixtures `ola_autocomplete.json`, `ola_nearby_worship.json`, `ola_details.json`, `ola_reverse.json`

**Interfaces:**
- Consumes: Task 1.
- Produces: `class OlaPlacesProvider(http: HttpClient, apiKey: String, requestId: () -> String = { UUID.randomUUID().toString() }) : PlacesProvider` with `id = "ola"`.

- [ ] **Step 1: Check for the key.** If `SilentZone/local.properties` has no `OLA_MAPS_API_KEY`, stop and ask the user to add it (sign up at maps.olakrutrim.com). Do not guess response formats.

- [ ] **Step 2: Probe the live API and save fixtures.** With the key, call from a desktop shell: autocomplete (`/places/v1/autocomplete?input=st mary&location=12.9716,77.5946`), nearby (`/places/v1/nearbysearch` with `location=12.9716,77.5946`, `radius=1500`, `types` = the WORSHIP list), details (`/places/v1/details?place_id=<one from nearby>`), reverse (`/places/v1/reverse-geocode?latlng=12.9837,77.6046`). Confirm the exact paths, the `types` values Ola accepts and returns, and the field names. Also fetch the styles list (`/tiles/vector/v1/styles.json`) and record the light, dark and any satellite style names for Task 5. Strip `api_key` from saved files. Update `PlaceCategories` Ola types to what Ola actually returns, keeping Task 1's tests green.

- [ ] **Step 3: Write the failing tests** (fake `HttpClient`):
  - `requestsCarryKeyAndRequestId`: every URL contains `api_key=TEST` and every request has an `X-Request-Id` header.
  - `nearbySendsLocationRadiusAndTypes`: URL contains `location=12.9716,77.5946`, `radius=1500`, and each WORSHIP Ola type.
  - `nearbyParsesNameCoordinatesAndCategory`: results have non-blank names, coordinates from the fixture, `category == WORSHIP`, ids prefixed `ola:`.
  - `olaKeepsUnicodeNames`: a non-Latin name in the fixture survives unchanged.
  - `autocompleteParsesPrimarySecondary`: first suggestion's `primary`/`secondary` match the fixture's structured formatting.
  - `resolveUsesDetailsWhenSuggestionLacksCoordinates`.
  - `quotaIsQuota`: HTTP 429 → `PlacesException(QUOTA)`.
  - `invalidKeyIsUnavailable`: HTTP 401 and 403 → `PlacesException(UNAVAILABLE)`.
  - `malformedBodyIsUnavailable`: body `"<html>"` → `PlacesException(UNAVAILABLE)`.

- [ ] **Step 4: Run** tests — expected FAIL.

- [ ] **Step 5: Implement `OlaPlacesProvider`** against the confirmed formats. `suggest` skips queries shorter than 2 characters.

- [ ] **Step 6: Run** tests — expected PASS.

- [ ] **Step 7: Commit** — `git commit -m "Add Ola Maps places provider"` (verify with `git show --stat` that no file contains the real key).

---

### Task 4: Places repository

**Files:**
- Create: `app/src/main/java/com/silentzone/data/places/PlacesRepository.kt`
- Modify: `app/src/main/java/com/silentzone/SilentZoneApp.kt` (add `val placesRepository by lazy { PlacesRepository.create(this) }`)
- Test: `app/src/test/java/com/silentzone/places/PlacesRepositoryTest.kt`

**Interfaces:**
- Consumes: `PlacesProvider`, `OlaPlacesProvider`, `OsmPlacesProvider`, `UrlConnectionHttpClient`, `DeletedPlacesStore.isPlaceDeleted(context, name, lat, lng)`.
- Produces:
  - `class PlacesRepository(primary: PlacesProvider, fallback: PlacesProvider?, isHidden: (Place) -> Boolean = { false })` — `fallback` is null when `primary` is already OSM.
  - `fun nearby(center: GeoPoint, radiusMeters: Int, categories: Set<String>): Flow<List<Place>>`
  - `suspend fun suggest(query: String, near: GeoPoint?): List<Suggestion>`
  - `suspend fun resolve(s: Suggestion): Place?`
  - `suspend fun placeAt(point: GeoPoint): Place?`
  - `val usingOla: Boolean`
  - `companion object { fun create(context: Context): PlacesRepository }` — Ola + OSM fallback when `BuildConfig.OLA_MAPS_API_KEY` is not blank, else OSM alone; `isHidden` wired to `DeletedPlacesStore`.

- [ ] **Step 1: Write the failing tests** (fake providers; `runTest`):
  - `nearbyEmitsAfterEachCategoryAndEndsSortedCappedDeduped`: two categories; fake returns 40 places each, including one duplicate id and one same-name-within-30 m pair; collected emissions count is 2; final list is sorted by `distanceMeters` ascending, has ≤ 60 items, no duplicate ids, and the same-name pair appears once.
  - `distanceIsComputedFromCenter`: a place 1000 m north of the centre has `distanceMeters` in 990..1010.
  - `olaUnavailableFallsBackToOsm`: primary throws `UNAVAILABLE` for `nearby` and `suggest`; results come from the fallback.
  - `olaQuotaFallsBackToOsm`.
  - `offlineIsNotRetried`: primary throws `OFFLINE`; fallback is never called; the exception reaches the collector.
  - `cancellationPropagates`: cancelling the collecting job cancels in-flight provider calls (fake suspends with `awaitCancellation` and records cancellation).
  - `hiddenPlacesAreFiltered`.
  - `concurrencyIsBounded`: with 7 categories and a fake that tracks in-flight calls, max in-flight ≤ 3 for an Ola-id primary and ≤ 2 for an OSM-id primary.

- [ ] **Step 2: Run** — expected FAIL.

- [ ] **Step 3: Implement.** Dedupe name comparison uses `DeletedPlacesStore.normalize` (make it `internal`, already is) and `Location.distanceBetween` < 40 m. Concurrency via `Semaphore(if (primary.id == "ola") 3 else 2)`.

- [ ] **Step 4: Run** — expected PASS.

- [ ] **Step 5: Commit** — `git commit -m "Add places repository with fallback and streaming nearby"`

---

### Task 5: Map styles and the MapLibre map

**Files:**
- Modify: `app/build.gradle.kts` (add `implementation("org.maplibre.gl:android-sdk:11.8.0")`)
- Create: `app/src/main/java/com/silentzone/ui/map/MapStyles.kt`, `app/src/main/java/com/silentzone/ui/map/HushMap.kt`
- Test: `app/src/test/java/com/silentzone/places/MapStylesTest.kt`

**Interfaces:**
- Consumes: `BuildConfig.OLA_MAPS_API_KEY`, style names recorded in Task 3 Step 2.
- Produces:
  - `object MapStyles { fun url(useOla: Boolean, dark: Boolean, satellite: Boolean): String; fun satelliteAvailable(useOla: Boolean): Boolean; fun freeFallback(dark: Boolean): String }` — OpenFreeMap `https://tiles.openfreemap.org/styles/liberty` for light; dark uses OpenFreeMap's dark style if it exists, else `liberty` plus `HushMap` applying `darkOverrides`.
  - `@Composable fun HushMap(styleUrl: String, fallbackStyleUrl: String, camera: GeoPoint, zoom: Double, radiusMeters: Float?, showUserLocation: Boolean, onCameraIdle: (GeoPoint) -> Unit, onPoiTap: (name: String, point: GeoPoint) -> Unit, modifier: Modifier = Modifier)`

- [ ] **Step 1: Write the failing test** `MapStylesTest`:
  - `olaStylesCarryKeyAndDifferByTheme`: with Ola, light and dark URLs differ, both start with `https://api.olamaps.io/tiles/vector/v1/styles/` and contain `api_key=`.
  - `freeStylesNeedNoKey`: `url(useOla = false, …)` starts with `https://tiles.openfreemap.org/styles/`.
  - `satelliteOnlyWhenOlaOffersIt`: `satelliteAvailable(false) == false`; `satelliteAvailable(true)` equals whether Task 3 found a satellite style.

- [ ] **Step 2: Run** — expected FAIL. **Step 3: Implement `MapStyles`.** **Step 4: Run** — expected PASS.

- [ ] **Step 5: Implement `HushMap`.** `MapLibre.getInstance(context)` once; `MapView` in `AndroidView` with `onStart/onResume/onPause/onStop/onDestroy` forwarded from `LocalLifecycleOwner`. Radius drawn as a GeoJSON polygon (64-point circle) with fill `Hush.colors.quiet` at 18% alpha and a 2 dp outline. POI taps: `map.queryRenderedFeatures(screenPoint)` filtered to features with a non-blank `name` and point geometry. On `MapView.OnDidFailLoadingMapListener` switch to `fallbackStyleUrl` once. Location dot via MapLibre `LocationComponent` only when location permission is granted. Attribution and logo enabled.

- [ ] **Step 6: Run** `.\build-check.ps1 -Tasks "testDebugUnitTest assembleDebug"` — expected PASS.

- [ ] **Step 7: Commit** — `git commit -m "Add MapLibre map and style selection"`

---

### Task 6: Nearby tab on the repository

**Files:**
- Modify: `ui/dashboard/DashboardViewModel.kt` (scan uses `placesRepository.nearby`; `discoveredPlaces: StateFlow<List<Place>>`; `draftFor(place: Place)`; location rule)
- Modify: `ui/dashboard/SmartCategoryScreen.kt` (row text `"${place.typeLabel}, ${formatDistance} away"`; type `Place`; streaming progress line)
- Modify: `ui/dashboard/DashboardScreen.kt` (types only; `previewPlace: Place?`)
- Modify: `data/places/SmartCategoryManager.kt` (remove `discoverPlaces` and its `PlaceDiscoveryService` parameter; keep `defaultsFor`, `ALL_CATEGORIES`)
- Test: `app/src/test/java/com/silentzone/places/NearbyLocationRuleTest.kt`

**Interfaces:**
- Consumes: `PlacesRepository.nearby`, `PlacesException.Kind`.
- Produces: `ScanState` gains `data class Partial(val done: Int, val total: Int) : ScanState`; `ScanState.Failed.Reason` becomes `{ NO_LOCATION, OFFLINE }`; `fun usableForNearby(accuracyMeters: Float?, ageMs: Long): Boolean` in `ProximityPolicy` (Java, so the CI policy check covers it).

- [ ] **Step 1: Write the failing test** `NearbyLocationRuleTest`: `usableForNearby(300f, 300_000)` true; `usableForNearby(301f, 0)` false; `usableForNearby(50f, 300_001)` false; `usableForNearby(null, 0)` false. Add the same four checks to `tests/ProximityPolicyCheck.java`.

- [ ] **Step 2: Run** — expected FAIL. **Step 3: Implement** `ProximityPolicy.usableForNearby` and the ViewModel/screen changes. Copy: no location → "Turn on location, or search a place by name."; offline → "Search needs internet. Check your connection and try again."; while streaming → "Searching… {done} of {total} kinds checked".

- [ ] **Step 4: Run** tests and the standalone policy check (`javac … && java … ProximityPolicyCheck`) — expected PASS.

- [ ] **Step 5: Commit** — `git commit -m "Run Nearby search through the places repository"`

---

### Task 7: Location picker

**Files:**
- Create: `ui/map/LocationPickerState.kt`, `ui/map/LocationPicker.kt`
- Test: `app/src/test/java/com/silentzone/places/LocationPickerStateTest.kt`

**Interfaces:**
- Consumes: `PlacesRepository` (`suggest`, `resolve`, `placeAt`), `HushMap`, `MapStyles`.
- Produces:
  - `class LocationPickerState(repo: PlacesRepository, scope: CoroutineScope, initial: GeoPoint?, initialName: String, initialRadius: Float, radiusRange: ClosedFloatingPointRange<Float>)` with observable `query: String`, `suggestions: List<Suggestion>`, `center: GeoPoint?`, `chosenName: String`, `typeAndArea: String?`, `radius: Float`, `canConfirm: Boolean`, and methods `onQueryChange(String)`, `onSuggestionChosen(Suggestion)`, `onCameraIdle(GeoPoint)`, `onPoiTap(String, GeoPoint)`, `onRadiusChange(Float)`, `onMyLocation(GeoPoint)`.
  - `@Composable fun LocationPicker(initial: GeoPoint?, initialName: String, initialRadius: Float, radiusRange: ClosedFloatingPointRange<Float>, accent: Color, onCurrentLocation: suspend () -> Location?, onDismiss: () -> Unit, onConfirm: (name: String, lat: Double, lng: Double, radius: Float) -> Unit)` — full-screen `Dialog` with `usePlatformDefaultWidth = false`.

- [ ] **Step 1: Write the failing tests** (`runTest` with `StandardTestDispatcher`; a real `PlacesRepository(primary = fakeProvider, fallback = null)` where `fakeProvider` records calls and can delay responses):
  - `suggestionsDebounced300ms`: three keystrokes within 200 ms trigger one `suggest` call, made 300 ms after the last.
  - `newerQueryCancelsOlder`: a slow first query finishing after a second one does not replace the second's results.
  - `blankOrShortQueryClearsSuggestions`: `""` and `"a"` → empty list, zero calls.
  - `reverseLookupDebounced400ms`: two `onCameraIdle` calls 100 ms apart → one `placeAt`, for the second point.
  - `staleReverseLookupIsDropped`: a slow `placeAt` for point A finishing after `onCameraIdle(B)` leaves `chosenName` from B.
  - `poiTapAppliesNameImmediately`: after `onPoiTap("ISKCON", p)`, `chosenName == "ISKCON"` and `center == p` before any `placeAt` completes; a later `placeAt` result fills `typeAndArea` but does not overwrite the name.
  - `cannotConfirmWithoutALocation`: with `initial = null`, `canConfirm == false` until `onCameraIdle` or `onMyLocation`.
  - `radiusClampedToRange`.

- [ ] **Step 2: Run** — expected FAIL. **Step 3: Implement `LocationPickerState`** (one `Job` per concern: `suggestJob`, `reverseJob`; cancel before relaunch).

- [ ] **Step 4: Run** — expected PASS.

- [ ] **Step 5: Implement `LocationPicker` UI** per spec §4.8 layout: top search field with suggestion rows (name, area, distance); `HushMap` filling the screen with a fixed centre pin drawn as an overlay; right-side buttons for satellite (only if `MapStyles.satelliteAvailable`) and my location; bottom card with name, type and area, radius slider, primary "Use this place" (disabled when `!canConfirm`). When the radius changes or a place is chosen, the camera animates so the whole circle fits with 48 dp padding (`HushMap` gains a `fitRadius: Boolean` trigger for this). Opening with no initial point and no current location shows India at zoom 4 (`GeoPoint(22.0, 79.0)`).

- [ ] **Step 6: Commit** — `git commit -m "Add location picker with fixed pin and live suggestions"`

---

### Task 8: Switch over, remove old code, verify

**Files:**
- Modify: `ui/dashboard/DashboardScreen.kt` (both `InteractiveMapPickerDialog` uses → `LocationPicker`; zone radius range `100f..1000f`, trip `200f..3000f`)
- Modify: `SilentZoneApp.kt` (remove osmdroid config and `placeDiscoveryService`)
- Modify: `app/build.gradle.kts` (remove osmdroid)
- Delete: `data/places/PlaceDiscoveryService.kt`, `ui/map/InteractiveMapPicker.kt`
- Modify: `app/src/test/java/com/silentzone/SmartCategoryModelTest.kt` (drop the regex and `DiscoveredPlace` tests; keep default-rule tests)
- Modify: `SilentZone/RELEASE.md` (Ola key section; replace the OSM tile policy section with Ola + OpenFreeMap attribution notes)

- [ ] **Step 1: Make the switch and deletions.** `grep -rn "osmdroid\|PlaceDiscoveryService\|InteractiveMapPicker\|DiscoveredPlace" app/src` returns nothing.

- [ ] **Step 2: Run** `.\build-check.ps1 -Tasks "testDebugUnitTest lintDebug assembleDebug assembleRelease"` — expected `EXIT=0`, 0 lint errors.

- [ ] **Step 3: Emulator check with the key** (install `app-debug.apk`, location `12.9716,77.5946`): map sharp in light and dark with no inverted colours; typing "St Mary" lists St. Mary's Basilica near the top; tapping a temple label fills its name; Nearby with Worship + Cinemas within 2 km lists real places with type labels and no roads; the release build starts and shows the map (R8 kept MapLibre).

- [ ] **Step 4: Emulator check without the key** (remove it from `local.properties`, rebuild): map loads from OpenFreeMap, suggestions and Nearby work, no satellite button.

- [ ] **Step 5: Commit** — `git commit -m "Switch editors to the new picker and remove osmdroid"`

---

## Addendum (2026-11-05): hardening from device verification

Added after emulator checks with and without an Ola key. Spec overrides are recorded as rulings in the SDD ledger: OSM nearby uses one combined Overpass query (public servers take 35–40 s per query), and `suggest` merges Ola with Photon when Ola is primary (Ola's autocomplete missed St. Mary's Basilica 1.8 km away).

### Task 9: Place data quality

**Files:**
- Modify: `data/places/OsmPlacesProvider.kt`, `data/places/OlaPlacesProvider.kt`, `data/places/PlacesRepository.kt`
- Create: `data/places/PlaceText.kt` (name cleanup + similarity helpers)
- Test: `OsmPlacesProviderTest.kt`, `OlaPlacesProviderTest.kt`, `PlacesRepositoryTest.kt`, new `PlaceTextTest.kt`

**Interfaces:**
- Consumes: existing providers and repository; `PlaceCategories.osmSelectors`.
- Produces: `object PlaceText { fun decodeEntities(s: String): String; fun cleanArea(area: String?): String?; fun sameVenue(a: Place, b: Place): Boolean }`; `PlacesProvider` interface unchanged.

- [ ] **Step 1: Write failing tests.**
  - `PlaceTextTest.decodesHtmlEntities`: `"Maison DU Brownie &amp; Cheese Cake"` → `"Maison DU Brownie & Cheese Cake"`; `&#39;`, `&quot;`, `&lt;`, `&gt;`, `&apos;`, numeric `&#x27;` decoded; plain text unchanged.
  - `PlaceTextTest.cleanAreaRemovesRepeatedPlaceNames`: `"Shivajinagar, Shivaji Nagar, Bengaluru"` → `"Shivajinagar, Bengaluru"` (parts equal after lowercasing and removing spaces count as one; keep the first); `"Ashok Nagar, Bengaluru"` unchanged; null → null.
  - `PlaceTextTest.sameVenueMatchesNameVariantsAtTheSameSpot`: `"Maison DU Brownie & Cheese Cake Pvt Ltd"` and `"Maison DU Brownie And Cheese Cake"` 10 m apart → true; same names 60 m apart → false; `"Chaayos"` vs `"Neon Market"` 5 m apart → false. Rule: distance < 25 m AND token-set Jaccard ≥ 0.6 after lowercasing, `&`→`and`, removing punctuation and the tokens {pvt, ltd, private, limited, the}.
  - `OlaPlacesProviderTest.placeholderPointsAreDroppedWithinThirtyMetres`: a prediction at `12.97152,77.59448` (≈3 m from `12.9715,77.5945`) is dropped; one 100 m away is kept.
  - `OlaPlacesProviderTest.namesAreEntityDecoded`: a prediction named `"A &amp; B"` yields `name == "A & B"`; also for suggestions and `placeAt`.
  - `OsmPlacesProviderTest.allCategoriesShareOneOverpassQuery`: calling `nearby` for WORSHIP then THEATER with the same centre and radius (within 2 minutes) makes ONE `postForm` whose query contains both categories' selectors; both calls return only their own category's places.
  - `OsmPlacesProviderTest.concurrentCategoriesWaitForTheSameQuery`: 3 concurrent `nearby` calls for different categories → exactly one request.
  - `OsmPlacesProviderTest.mirrorOrderAndTimeout`: mirrors default to `https://overpass-api.de/api/interpreter` then `https://maps.mail.ru/osm/tools/overpass/api/interpreter`; the query uses `[timeout:55]`.
  - `PlacesRepositoryTest.suggestMergesOlaAndPhotonWhenOlaIsPrimary`: primary id `"ola"` returns A (2.9 km) and B (9.8 km); fallback returns C (1.8 km) and a same-venue copy of A → result is C, A, B (sorted by distance from `near` when coordinates exist; coordinate-less items after, in provider order), cap 8; a failure of either side still returns the other side's results; both failing throws the primary's exception.
  - `PlacesRepositoryTest.nearbyDedupesSameVenueVariants`: two places from different categories passing `sameVenue` → only the nearer remains.

- [ ] **Step 2: Run** — expected FAIL.

- [ ] **Step 3: Implement.**
  - `OsmPlacesProvider.nearby`: build one Overpass query covering ALL Hush categories for `(center rounded to 4 dp, radius)`; cache the parsed elements for 2 minutes keyed on that pair; concurrent callers share the in-flight request (`Mutex` + `Deferred` map); each call filters the shared list to its category. Read timeout 60 s (`UrlConnectionHttpClient(10_000, 60_000, USER_AGENT)` in `PlacesRepository.create`); mirrors per the test; `[timeout:55]`. Failures are not cached.
  - `OlaPlacesProvider`: decode entities on every name and secondary text; placeholder filter uses distance < 30 m.
  - Both providers: `area` passed through `PlaceText.cleanArea`.
  - `PlacesRepository.suggest`: when `usingOla` and a fallback exists, query both concurrently and merge as specified; otherwise unchanged.
  - `PlacesRepository` merge: duplicates also when `PlaceText.sameVenue` (keep the nearer).

- [ ] **Step 4: Run** — expected PASS; full suite green.

- [ ] **Step 5: Commit** — `git commit -m "Clean place names, share one Overpass query, merge suggestions"`

---

### Task 10: Picker and Nearby polish

**Files:**
- Modify: `ui/map/LocationPicker.kt`, `ui/map/LocationPickerState.kt`, `ui/dashboard/DashboardViewModel.kt`
- Test: `LocationPickerStateTest.kt`, new `NearbyScanTest.kt` (or extend an existing ViewModel-level test if one exists)

**Interfaces:**
- Consumes: `PlaceText.decodeEntities`, `DeletedPlacesStore.normalize`, `ProximityPolicy.usableForNearby`.
- Produces: no new public API.

- [ ] **Step 1: Write failing tests.**
  - `LocationPickerStateTest.poiTapKeepsTypeOnlyWhenLookupMatchesTheTappedPlace`: after `onPoiTap("JW Marriott Hotel Bengaluru", p)`, a `placeAt` result named `"Senzone Hospital"` with typeLabel `"Airport"` leaves `typeAndArea` as the area only (`"Ashok Nagar, Bengaluru"`); a result named `"JW Marriott Hotel Bengaluru"` (normalised equal) gives `"Hotel in Ashok Nagar, Bengaluru"`-style text with its typeLabel.
  - `LocationPickerStateTest.poiNamesAreEntityDecoded`: `onPoiTap("A &amp; B", p)` → `chosenName == "A & B"`.
  - Nearby scan state (ViewModel or extracted pure function): when a scan starts, state is `Partial(0, total)` immediately (progress line visible before the first result); location choice: if the fresh fix fails `usableForNearby` but the cached `userLocation` passes, the cached one is used.

- [ ] **Step 2: Run** — expected FAIL.

- [ ] **Step 3: Implement.**
  - `LocationPicker`: apply `WindowInsets.safeDrawing` (navigation bars at the bottom, status bars at the top) so "Use this place" sits above the navigation bar and the search bar below the status bar; the status-bar area uses the screen's background colour, not the dialog scrim.
  - `LocationPickerState`: type line rule per the test; decode entities in tapped names.
  - `DashboardViewModel`: `Partial(0, total)` at scan start; cached-fix fallback.

- [ ] **Step 4: Run** — expected PASS; full `testDebugUnitTest assembleDebug` green.

- [ ] **Step 5: Commit** — `git commit -m "Keep the picker clear of system bars; trust tapped names"`

---

### Task 11: Fast free Nearby (Photon first, Overpass as backup)

Measured 2026-11-05 at Indiranagar (12.9719, 77.6412), 1 km:
- **Overpass, all categories in one query:** 39 s and 370 elements on overpass-api.de. An immediate second query got HTTP 502 "server at capacity"; maps.mail.ru returned 504 both times.
- **Photon `/reverse` with `osm_tag` filters:** about 1 s per category, results sorted by distance.
  - `radius` (km, decimals such as 0.3 work) is respected, and `limit` goes up to 50.
  - Repeated `osm_tag` parameters are OR'ed, and key-only filters (`osm_tag=office`) work.
  - Feature properties: `name`, `osm_type`, `osm_id`, `osm_key`, `osm_value`, `street`, `locality`, `city`, `county`, `state`, `postcode`, `country`.

Ruling R23 in the ledger overrides spec section 4.4 for the free path: Photon first, with the shared Overpass query from Task 9 as the backup.

**Files:**
- Modify: `data/places/PlaceCategories.kt`, `data/places/OsmPlacesProvider.kt`
- Test: `OsmPlacesProviderTest.kt`, `PlaceCategoriesTest.kt` (or wherever the category tables are tested), new fixtures `photon_reverse_*.json` (hand-made, no key, real-looking Bengaluru data)

**Interfaces:**
- Consumes the Photon HTTP client from the Task 9 fix round (5 s connect / 10 s read) and the shared Overpass `placesIn` from Task 9.
- Produces `PlaceCategories.photonTags(category): List<String>`. `PlacesProvider` is unchanged.

- [ ] **Step 1: Write failing tests.**
  - `PlaceCategories.photonTags` equals, for each category:
    - WORSHIP `amenity:place_of_worship`
    - THEATER `amenity:cinema`, `amenity:theatre`
    - LIBRARY `amenity:library`
    - OFFICE `office`, `amenity:coworking_space`, `amenity:conference_centre`
    - COLLEGE `amenity:college`, `amenity:university`, `amenity:school`
    - HEALTHCARE `amenity:hospital`, `amenity:clinic`, `amenity:doctors`
    - CAFE `amenity:cafe`

    Every `SmartCategoryManager.ALL_CATEGORIES` entry has tags.
  - `nearbyAsksPhotonReverseWithCategoryTags`:
    - One GET to `https://photon.komoot.io/reverse` with `lat`, `lon`, `radius=1` for 1000 m and `radius=0.3` for 300 m (plain decimal, no exponent), `limit=50`, and one `osm_tag` per tag (URL-encoded).
    - No Overpass request.
  - `photonNearbyBuildsPlaces`:
    - Places come from the fixture in Photon's order, with the requested category.
    - `typeLabel` comes from `osm_key`/`osm_value` through the existing label rules.
    - Area comes from the same cleaned Photon secondary text that suggestions use. `id` uses the same scheme as Photon suggestions.
    - Unnamed features are dropped. Features farther than `radiusMeters` from the centre are dropped.
  - `photonUnavailableFallsBackToSharedOverpassQuery`: Photon HTTP 5xx or a malformed body → the Task 9 shared Overpass query answers that category.
  - `photonOfflineIsNotRetriedOnOverpass`: an offline Photon → `OFFLINE`, and no Overpass request.
  - `photonEmptyResultDoesNotAskOverpass`: 200 with zero features → empty list, and no Overpass request.
  - Update the Task 9 Overpass tests so they reach Overpass through the Photon-failure path. Do not weaken their assertions.

- [ ] **Step 2: Run** — expected FAIL.

- [ ] **Step 3: Implement.**
  - `OsmPlacesProvider.nearby`:
    - Call Photon reverse on the Photon client.
    - On `PlacesException` `UNAVAILABLE` or `QUOTA`, use `placesIn` (the shared Overpass query) filtered to the category, as Task 9 does now.
    - On `OFFLINE`, rethrow. Always rethrow `CancellationException`.
  - Keep `RELEASE.md` accurate if it names the free Nearby source.

- [ ] **Step 4: Run** — expected PASS; full `testDebugUnitTest assembleDebug` green.

- [ ] **Step 5: Commit** — `git commit -m "Search nearby places through Photon first on the free path"`

---

### Task 12: Progressive suggestions (Ola first, Photon merged in)

Measured 2026-11-05 for "st mary" near Indiranagar:
- Ola autocomplete answers in 0.24–0.71 s.
- Photon `/api` takes 2.8–4.6 s with any parameter set (no lat/lon, lat/lon, `lang`, `bbox`, `zoom` + `location_bias_scale`).
- Because Task 9's merged `suggest` waits for both, suggestions took 5–13 s to appear on the emulator.

Ruling R26 in the ledger: show Ola's answer as soon as it arrives, then the merged list when Photon answers.

**Files:**
- Modify: `data/places/PlacesRepository.kt`, `ui/map/LocationPickerState.kt`
- Test: `PlacesRepositoryTest.kt`, `LocationPickerStateTest.kt`

**Interfaces:**
- Produces `PlacesRepository.suggestions(query: String, near: GeoPoint?): Flow<List<Suggestion>>`.
  - Under Ola with a fallback, it emits up to twice: first whichever side answers first (merged on its own, which sorts and caps it), then the merged list of both sides once the second side answers successfully. When the second side fails, nothing more is emitted. When both fail, it throws the primary's failure and emits nothing.
  - Without Ola, it emits once (`withFallback`).
  - `CancellationException` is always rethrown.
- `suggest(query, near)` stays, returning the last emission. Existing tests keep passing.

- [ ] **Step 1: Write failing tests.**
  - `PlacesRepositoryTest.suggestionsShowOlaFirstThenMergeInPhoton` (virtual time): Ola answers [A at 2 km] after 300 ms and Photon answers [B at 1 km] after 3000 ms. Emissions: [A] at t=300, then [B, A] at t=3000.
  - `suggestionsEmitOnceWhenOneSideFails`:
    - Photon fails → one emission of Ola's results.
    - Ola fails with QUOTA → one emission of Photon's results, when Photon answers.
  - `suggestionsThrowThePrimaryFailureWhenBothFail`: nothing is emitted.
  - `suggestionsWithoutOlaEmitOnce`.
  - `LocationPickerStateTest.suggestionsUpdateWhenTheSlowerSideArrives`: the list shows Ola's results first, then the merged list.
  - `LocationPickerStateTest.olderQueryNeverOverwritesNewer`: a slow Photon emission for "st m" that arrives after "st mary" has started is dropped.

- [ ] **Step 2: Run** — expected FAIL.

- [ ] **Step 3: Implement.**
  - The repository's `suggestions` is a `channelFlow` with two `async` / `attempt` calls. Emit on the first success, then emit the merge when the second succeeds.
  - `LocationPickerState.onQueryChange` collects `repo.suggestions(q, camera)` inside the debounced job. It sets `suggestions` on each emission whose generation is current. A failure with nothing emitted leaves the list empty, as it does now.
  - The 300 ms debounce and cancel-on-newer-keystroke are unchanged.

- [ ] **Step 4: Run** — expected PASS; full `testDebugUnitTest assembleDebug` green.

- [ ] **Step 5: Commit** — `git commit -m "Show Ola suggestions at once and add Photon's when they arrive"`
