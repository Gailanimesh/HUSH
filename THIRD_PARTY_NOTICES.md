# Third-party notices

Hush is © 2026 Gail Animesh K and released under the [MIT License](LICENSE).

Hush contains no source code copied from other projects. It is built on the open-source libraries below, which are bundled in the APK and keep their own licenses, and it uses the online services listed further down.

## Libraries bundled in the app

| Library | Copyright | License |
|---|---|---|
| [Android Jetpack (AndroidX)](https://developer.android.com/jetpack/androidx): Core, Core Splashscreen, Activity, Fragment, Lifecycle, Room, SQLite, Jetpack Compose UI, Foundation, Animation, Material 3, Material Icons | The Android Open Source Project | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) | JetBrains s.r.o. and Kotlin contributors | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | JetBrains s.r.o. and contributors | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [MapLibre Native for Android](https://github.com/maplibre/maplibre-native) | MapLibre contributors; Mapbox | [BSD 2-Clause](https://github.com/maplibre/maplibre-native/blob/main/LICENSE.md) |
| [MapLibre Java (GeoJSON, Turf)](https://github.com/maplibre/maplibre-java) | MapLibre contributors; Mapbox | [MIT](https://github.com/maplibre/maplibre-java/blob/main/LICENSE) |
| [MapLibre Gestures for Android](https://github.com/maplibre/maplibre-gestures-android) | MapLibre contributors; Mapbox | [BSD 2-Clause](https://github.com/maplibre/maplibre-gestures-android/blob/main/LICENSE.md) |
| [OkHttp](https://github.com/square/okhttp) and [Okio](https://github.com/square/okio) | Square, Inc. | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Timber](https://github.com/JakeWharton/timber) | Jake Wharton | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Gson](https://github.com/google/gson) | Google Inc. | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Guava ListenableFuture](https://github.com/google/guava) | The Guava Authors | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [JetBrains Java Annotations](https://github.com/JetBrains/java-annotations) | JetBrains s.r.o. | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Google Play services](https://developers.google.com/android/guides/overview) (Location, Base, Basement, Tasks) | Google LLC | Proprietary, distributed under the [Android Software Development Kit License](https://developer.android.com/studio/terms) |

The Apache 2.0, BSD and MIT licenses allow these libraries to be used and redistributed in Hush, provided their copyright notices and licenses are kept, as this file does.

Hush uses your phone's own system fonts. No font or image from another project is bundled.

## Map data and online services

Hush calls these services from your phone. None of their code is included in the app.

| Service | Used for | Terms |
|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/copyright) | All map and place data from the services below | Data © OpenStreetMap contributors, available under the [Open Database License (ODbL)](https://opendatacommons.org/licenses/odbl/) |
| [OpenFreeMap](https://openfreemap.org) | Map tiles and the "Liberty" map style | Free public instance; tiles © [OpenMapTiles](https://openmaptiles.org/) ([CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/)) |
| [Photon](https://photon.komoot.io) by komoot | Place search | Free public API under komoot's fair-use terms |
| [Overpass API](https://overpass-api.de) and its [mail.ru mirror](https://maps.mail.ru/osm/tools/overpass/) | Nearby places when Photon can't answer | Free public instances under their usage policies |
| [Ola Maps](https://maps.olakrutrim.com) | Map and search, only in builds made with an Ola Maps key | [Ola Maps terms of service](https://maps.olakrutrim.com) |
| Android Geocoder | Fast on-device place names | Part of Android |

The map shows its attribution ("OpenFreeMap © OpenMapTiles, data © OpenStreetMap contributors") from the (i) button, as these licenses require.
