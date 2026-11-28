<img src="art/halation-lockup.png" width="420" alt="Halation">

# Halation

A cinematic Android companion for Spotify: synced lyrics on rain-streaked (or snowy, or misted) glass, living album art, and the playlist tools the official app is missing.

Play a song in Spotify, open Halation: the cover sits behind frosted, rain-covered glass, and the synced lyrics bulge out of it one line at a time, lighting up word by word as they're sung. Colours follow the cover; tilting the phone moves the light. Works with other music apps too; Spotify is preferred when several are active.

Only lyrics written in English letters are shown (English, or e.g. Urdu written in English); songs with lyrics only in other scripts show none.

Controls:
- **Tap** the screen: play/pause, skip, and a progress bar you can drag.
- **Swipe up/down**: browse the lyrics; while browsing, tap a line to jump the song to it. It drifts back to the current line after a few seconds.
- **Swipe sideways**: wipe the frost off the glass with your finger; it fogs back over.
- **Long-press**: looks (Rain, Drizzle, Storm, Misted, Snowfall, Clear), lyric timing, and under *More*: weather, frost, bulge, film grain, font weight, plus the FPS/HDR readout.

With nothing playing, placeholder lyrics loop as a demo.

## Setup
1. Install the APK and open it.
2. Tap **Allow access** and switch Halation on. Android calls this "notification access"; it's the only way an app can see what's playing. Halation only reads the music session (song, cover, position) and never reads your notifications.
3. If the switch is greyed out (Android does this for apps installed outside the Play Store): App info → ⋮ → **Allow restricted settings**, then try again.

No Spotify login is needed. Lyrics come from [LRCLIB](https://lrclib.net), a free, open lyrics database; the song's title, artist, album and length are sent there to find them. Not every song has synced lyrics.

Requires Android 13 or newer.

## Build
Needs JDK 17 and Android SDK 35 (point `sdk.dir` in `local.properties` at your SDK).

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest   # lyric parser tests

APK: app/build/outputs/apk/debug/app-debug.apk

## Install
USB debugging on:  adb install -r app/build/outputs/apk/debug/app-debug.apk
Or send the APK to the phone (e.g. LocalSend) and open it.

## Files
- app/src/main/res/raw/rain.agsl                    the glass shader (rain adapted from "Heartfelt" by BigWings, CC BY-NC-SA 3.0)
- app/src/main/java/dev/halation/MainActivity.kt   screen: layers, animation, gestures, controls
- app/src/main/java/dev/halation/NowPlaying.kt     follows the playing song via Android media sessions
- app/src/main/java/dev/halation/LrcLib.kt         fetches and parses synced lyrics
- app/src/main/java/dev/halation/Lyrics.kt         lyric layout, transitions, word timing, intro/gap lines
- app/src/main/java/dev/halation/GlassWipe.kt      finger wipes on the glass
- app/src/main/java/dev/halation/FrostTextures.kt  pre-made noise for the frost
- app/src/main/java/dev/halation/Grade.kt          colours pulled from the cover
- app/src/main/java/dev/halation/Tilt.kt           gyroscope (gravity sensor) tilt
- app/src/main/java/dev/halation/CoverBlur.kt      cheap CPU blur for the lyric glow/shadow masks
- app/src/main/res/drawable-nodpi/cover_night.jpg  fallback background (generated bokeh)
- app/src/main/res/font/unbounded.ttf              lyric font

## License
Code: MIT (see LICENSE).

Exception: `app/src/main/res/raw/rain.agsl` is adapted from "Heartfelt" by Martijn Steinrucken (BigWings),
https://www.shadertoy.com/view/ltffzl, and stays under CC BY-NC-SA 3.0 (attribution, non-commercial, share-alike).

Font: Unbounded, SIL Open Font License 1.1 (see licenses/Unbounded-OFL.txt).
