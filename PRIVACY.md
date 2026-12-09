# Hush privacy policy

_Last updated: 8 December 2026_

Hush is a free, open-source Android app. It has no accounts, no ads, no analytics and no server of its own.

## What Hush uses

**Location.** Hush uses your location, including in the background, for its two features:

- **Quiet places.** It silences your phone while you are inside a place you saved, and restores your sound when you leave.
- **Arrival alarms.** It wakes you when you get close to a stop you chose.

Background location lets both features work while Hush is closed. You can turn location access off at any time in Android's settings. Hush then stops tracking, and these features stop working.

**Do Not Disturb access, notifications and alarms.** These are used only to change your phone's sound mode, show Hush's status notification and ring arrival alarms.

## What stays on your phone

Your saved places, alarms and settings are stored only on your device. Hush never uploads them, and the app's data is excluded from Android cloud backups. Uninstalling Hush deletes all of it.

## What is sent to map services

The map and the place search need outside services to answer. When you use them, Hush sends these services positions (the map centre, the pin you dropped, or where you are searching nearby) and the text you type in search:

- **OpenStreetMap services:** [Photon](https://photon.komoot.io) for search, [Overpass API](https://overpass-api.de) and its public mirrors for nearby places, and [OpenFreeMap](https://openfreemap.org) for map tiles.
- **Your phone's own place search** (Android's geocoder, run by Google's location service on most phones), for search and for naming a dropped pin. Its maker's privacy policy covers it.
- **Ola Maps** ([api.olamaps.io](https://maps.olakrutrim.com)), only in builds that include an Ola Maps key.

These requests carry no name, account or device ID. They do carry your IP address, as every internet request does. Each service handles that data under its own privacy policy. Hush does not send them your saved places or your movement history.

## Children

Hush is not directed at children under 13 and does not knowingly collect their data.

## Changes and contact

Changes to this policy are published in this repository. For questions, [open an issue](https://github.com/Gailanimesh/HUSH/issues).
