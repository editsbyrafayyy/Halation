<img src="art/halation-icon-512.png" width="96" alt="Halation icon">

# Halation

A cinematic Android companion for Spotify: synced lyrics on rain-streaked glass, living album art, and the playlist tools the official app is missing.

Status: prototype. A placeholder background and lyrics behind frosted, rain-covered glass, with an FPS / HDR readout.

Requires Android 13 or newer.

## Build
Needs JDK 17 and Android SDK 35 (point `sdk.dir` in `local.properties` at your SDK).

    ./gradlew :app:assembleDebug

APK: app/build/outputs/apk/debug/app-debug.apk

## Install
USB debugging on:  adb install -r app/build/outputs/apk/debug/app-debug.apk
Or send the APK to the phone (e.g. LocalSend) and open it.

## Files
- app/src/main/res/raw/rain.agsl        the shader (adapted from "Heartfelt" by BigWings, CC BY-NC-SA 3.0)
- app/src/main/java/dev/halation/MainActivity.kt   screen, frame clock, FPS/HDR overlay
- app/src/main/java/dev/halation/Scene.kt          the picture behind the glass: cover + lyrics
- app/src/main/java/dev/halation/CoverBlur.kt      makes the blurred (haze) version of that picture
- app/src/main/res/drawable-nodpi/cover.jpg         placeholder background (generated night-city bokeh)
- app/src/main/res/font/unbounded.ttf               lyric font

## License
Code: MIT (see LICENSE).

Exception: `app/src/main/res/raw/rain.agsl` is adapted from "Heartfelt" by Martijn Steinrucken (BigWings),
https://www.shadertoy.com/view/ltffzl, and stays under CC BY-NC-SA 3.0 (attribution, non-commercial, share-alike).

Font: Unbounded, SIL Open Font License 1.1 (see licenses/Unbounded-OFL.txt).
