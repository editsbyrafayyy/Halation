<img src="art/halation-lockup.png" width="420" alt="Halation">

# Halation

A cinematic Android companion for Spotify: synced lyrics on rain-streaked (or snowy, or misted) glass, living album art, and the playlist tools the official app is missing.

Play a song in Spotify, open Halation: the cover sits behind frosted, rain-covered glass, and the synced lyrics bulge out of it one line at a time, lighting up word by word as they're sung. Colours follow the cover; tilting the phone moves the light. Works with other music apps too; Spotify is preferred when several are active.

Only lyrics written in English letters are shown (English, or e.g. Urdu written in English); songs with lyrics only in other scripts show none, unless you turn on the experimental *Romanise* setting.

Controls:
- **The dock** (bottom, fades back when untouched): settings, the song (title and progress), play/pause, next. Tap the song for the full controls; swipe it sideways to skip (left = next, right = previous).
- **Full controls**: drag the progress dot through the song (it moves when you let go, and shows the line you'd land on; slide back to where you started to cancel), skip, the music app's own buttons (like, shuffle, repeat... whatever it offers), up next, *Star line* and *Share line* (the current lyric as an image). Under **⋯**: lyric timing (earlier/later), sleep timer, *Sync lyrics*, *Journal*, *Settings*.
- **Hold a line**: a ring fills; let go of it full for *Star*, *Share*, *Copy* or *Play from here*.
- **Swipe up/down**: browse the lyrics. Tap a line once to bring it to the middle, again to play from it. They drift back to the current line after a few seconds.
- **Swipe sideways**: wipe the frost off the glass with your finger; it fogs back over.
- **Pinch**: make the lyrics bigger or smaller.
- **Tap** the glass: just wakes the dock (nothing opens by accident). Optional, off by default: double-tap the left or right side to skip 10 s.
- **Undo**: skips, seeks, jumps and removals show *Undo* at the top for a few seconds.
- **Settings** (the dock's sliders button): a sheet with Look (looks, background style, sharper covers, text size, font weight), Weather (weather, amount, frost, bulge, grain, halation), Lyrics (timing, romanise, double-tap) and App (frame rate, quality, screen on, a health readout).

Songs with no lyrics show their title and artist under the cover, which comes into focus as the glass clears, with a note (and *Try again*, *Show in English letters* or *Time them* when that would help). A new song changes over in one move: the cover, its colours and the lyrics together, while the frost briefly thickens.

Readability: each line checks how bright and busy the background right behind it is, turns dark on bright spots, and fogs the glass behind it a little over busy ones.

Heat: quality drops a step while the phone is warm (Quality: Auto) and comes back once it cools; after a minute paused and untouched, the glass stops redrawing until you touch it or play.

With nothing playing, placeholder lyrics loop as a demo; settings then offer test covers (white, black, busy...) for checking readability.

More:
- **Sync lyrics**: for songs whose lyrics aren't timed (or are timed badly), play the song and tap as each line starts. The timing is saved on your phone and used from then on; you can also publish it to LRCLIB so everyone gets it (optional, asked each time, no account).
- **Journal**: songs you've listened to (30 seconds or more), by day, and the lines you've starred. Kept only on the phone.
- **Widget**: cover, song, play/pause, and the current lyric line while Halation is open.
- **Screen saver**: Settings → Display → Screen saver → Halation shows the glass and lyrics while the phone charges.
- **Looks**: rain runs along gravity when you lean the phone, drops act as little lenses, the word being sung swells as it starts, and bright light gets a warm, film-like halation (adjustable). The glow colour is the cover's signature colour, picked the way Material You picks wallpaper colours.

## Setup
1. Install the APK and open it.
2. Tap **Allow access** and switch Halation on. Android calls this "notification access"; it's the only way an app can see what's playing. Halation only reads the music session (song, cover, position) and never reads your notifications.
3. If the switch is greyed out (Android does this for apps installed outside the Play Store): App info → ⋮ → **Allow restricted settings**, then try again.

No Spotify login is needed. Lyrics come from [LRCLIB](https://lrclib.net), a free, open lyrics database; the song's title, artist, album and length are sent there to find them. Not every song has synced lyrics. Lyrics and covers found are kept on the phone, so each song is looked up once.

*Sharper covers* (on by default, in settings): music apps often hand over a small cover, so Halation asks Apple's iTunes search or Deezer for a full-size copy, sending the song's title, artist and length. Turn it off to send nothing beyond LRCLIB.

Requires Android 13 or newer.

## Build
Needs JDK 17 and Android SDK 35 (point `sdk.dir` in `local.properties` at your SDK).

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest   # lyric parser, colour and sync tests

APK: app/build/outputs/apk/debug/app-debug.apk

## Install
USB debugging on:  adb install -r app/build/outputs/apk/debug/app-debug.apk
Or send the APK to the phone (e.g. LocalSend) and open it.

Or get release builds from the GitHub releases page, and updates with [Obtainium](https://github.com/ImranR98/Obtainium): add the app by this repository's URL.

## Releases (GitHub Actions)
Every push builds and tests the app (`.github/workflows/build.yml`; the debug APK is attached to the run). Pushing a tag like `v0.2` also builds a signed, shrunk release APK and publishes it as a GitHub release.

One-time setup for signing:
1. Make a keystore (keep it safe and private; losing it means users must reinstall to update):
   `keytool -genkeypair -v -keystore halation-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias halation`
2. In the repository: Settings → Secrets and variables → Actions → add `KEYSTORE_BASE64` (output of `base64 -w0 halation-release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`halation`) and `KEY_PASSWORD`.
3. `git tag v0.2 && git push origin v0.2`.

To sign locally instead, put `storeFile`, `storePassword`, `keyAlias`, `keyPassword` in `keystore.properties` (never committed, like the keystore) and run `./gradlew :app:assembleRelease`.

## Files
- app/src/main/res/raw/rain.agsl                    the glass shader (rain adapted from "Heartfelt" by BigWings, CC BY-NC-SA 3.0)
- app/src/main/java/dev/halation/MainActivity.kt   screen: layers, song changes, actions, frame pacing
- app/src/main/java/dev/halation/Scene.kt          what the glass shows per song, and how two blend during a change
- app/src/main/java/dev/halation/GlassGestures.kt  telling taps, holds, drags and pinches apart
- app/src/main/java/dev/halation/Controls.kt       the dock and the full controls
- app/src/main/java/dev/halation/Overlays.kt       undo, status pill, line menu, hold ring
- app/src/main/java/dev/halation/Icons.kt          the app's drawn icons
- app/src/main/java/dev/halation/SettingsPanel.kt  the settings sheet
- app/src/main/java/dev/halation/Settings.kt       saved settings (and per-song timing)
- app/src/main/java/dev/halation/Ui.kt             small shared pieces (chips, access card, readout)
- app/src/main/java/dev/halation/Backdrop.kt       what's behind the glass (poster / flow / full cover) and readability measuring
- app/src/main/java/dev/halation/ArtFetcher.kt     full-size covers (Apple / Deezer), saved on the phone
- app/src/main/java/dev/halation/Thermal.kt        phone temperature → quality level
- app/src/main/java/dev/halation/SleepTimer.kt     pause after a while or at the end of the song
- app/src/main/java/dev/halation/ShareCard.kt      the "Share line" image
- app/src/main/java/dev/halation/TestCovers.kt     hard covers for checking readability
- app/src/main/java/dev/halation/Romanizer.kt      experimental: other scripts in English letters
- app/src/main/java/dev/halation/SyncEditor.kt     tap-to-sync editor
- app/src/main/java/dev/halation/UserLyrics.kt     your own timings, and publishing to LRCLIB
- app/src/main/java/dev/halation/Journal.kt        listening journal and starred lines
- app/src/main/java/dev/halation/Widget.kt         home-screen widget (and background media listener)
- app/src/main/java/dev/halation/HalationDream.kt  screen saver
- app/src/main/java/dev/halation/ColorMath.kt      OKLCH colours and the signature-colour pick
- app/src/main/java/dev/halation/NowPlaying.kt     follows the playing song via Android media sessions
- app/src/main/java/dev/halation/LrcLib.kt         fetches, picks, saves and parses synced lyrics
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
