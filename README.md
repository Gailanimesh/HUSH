# Hush

**Your phone goes quiet where it should.** Hush is a free Android app that silences your phone at the places you choose and brings your sound back when you leave. On the bus or train, it wakes you before your stop.

**[Download Hush for Android](https://github.com/Gailanimesh/HUSH/releases/latest/download/Hush.apk)** · [Website](https://gailanimesh.github.io/HUSH/) · [Privacy](PRIVACY.md)

No ads, no account, no tracking. Android 8.0 or later.

[![Watch the 38-second Hush video](docs/media/hush-explainer-poster.jpg)](https://gailanimesh.github.io/HUSH/#watch)

*Watch the 38-second video: [on the website](https://gailanimesh.github.io/HUSH/#watch) or [download the MP4](https://gailanimesh.github.io/HUSH/media/hush-explainer.mp4).*

## What it does

- **Quiet places.** Save a place such as a classroom, office, cinema or place of worship. After you have been there a few minutes, Hush switches your phone to vibrate, silent (Android turns on Do Not Disturb with it) or Do Not Disturb. When you leave, it restores your ringer and volume exactly as they were.
- **Arrival alarms.** Pick your stop and Hush rings when you get close. It works from where you are, not a timer, so traffic and delays don't matter.
- **Works in the background.** Both features keep working with the app closed and after a restart, and Hush uses less GPS while you are still to save battery.
- **Private.** Your places and alarms stay on your phone. Maps and search use OpenStreetMap services.

## Install

1. On your Android phone, download **Hush.apk** from the [latest release](https://github.com/Gailanimesh/HUSH/releases/latest).
2. Open it. If Android asks, allow your browser to install unknown apps, then tap **Install**.
3. Open Hush and allow location **"All the time"**, so it works while the app is closed.

Play Protect may say it doesn't recognise the developer, because Hush isn't on the Play Store yet. Tap **More details → Install anyway**.

To get updates automatically, add this repository to [Obtainium](https://github.com/ImranR98/Obtainium).

## Build it yourself

You need Android Studio (or JDK 21 and the Android SDK).

```bash
cd SilentZone
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

The map works without any API key. Adding an Ola Maps key is optional: see [SilentZone/RELEASE.md](SilentZone/RELEASE.md).

## Releasing

Pushing a tag such as `v1.1.0` runs [the release workflow](.github/workflows/release.yml). It tests the app, builds a signed APK and publishes it as a GitHub Release. The tag must match `versionName` in `SilentZone/app/build.gradle.kts`, and the signing secrets must be set (listed at the top of the workflow).

## License and credits

Hush is released under the [MIT License](LICENSE). It is built on open-source libraries and OpenStreetMap data; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
