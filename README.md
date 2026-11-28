<img src="art/halation-lockup.png" width="420" alt="Halation">

# Halation

A cinematic Android companion for Spotify: synced lyrics on rain-streaked (or snowy, or misted) glass, living album art, and the playlist tools the official app is missing.

Play a song in Spotify, open Halation: the cover sits behind frosted, rain-covered glass, and the synced lyrics bulge out of it one line at a time, lighting up word by word as they're sung. Colours follow the cover; tilting the phone moves the light. Works with other music apps too; Spotify is preferred when several are active.

Only lyrics written in English letters are shown (English, or e.g. Urdu written in English); songs with lyrics only in other scripts show none, unless you turn on the experimental *Romanise* setting (common Urdu and Hindi words get their usual spellings, like "dil" and "mohabbat"; rarer words come out rough).

Controls:
- **The dock** (bottom, fades back when untouched): settings, the song (title and progress), play/pause, next. Tap the song for the full controls; swipe it sideways to skip (left = next, right = previous).
- **Full controls**: drag the progress dot through the song (it moves when you let go, and shows the line you'd land on; slide back to where you started to cancel), skip, the music app's own buttons (like, shuffle, repeat... whatever it offers), up next, *Star line* and *Share line* (the current lyric as an image). Under **⋯**: lyric timing (earlier/later), sleep timer, *All lyrics* (the whole song on one page; tap a line to play from it), *Wrong lyrics?* (other versions on LRCLIB, or search by title and artist; your pick is kept for the song), *Sync lyrics*, *Journal*, *Settings*.
- **Hold a line**: a ring fills; let go of it full for *Star*, *Share*, *Copy* or *Play from here*.
- **Swipe up/down**: browse the lyrics. Tap a line once to bring it to the middle, again to play from it. They drift back to the current line after a few seconds.
- **Swipe sideways**: wipe the frost off the glass with your finger; it fogs back over.
- **Pinch**: make the lyrics bigger or smaller.
- **Tap** the glass: just wakes the dock (nothing opens by accident). Optional, off by default: double-tap the left or right side to skip 10 s.
- **Undo**: skips, seeks, jumps and removals show *Undo* at the top for a few seconds.
- **Settings** (the dock's sliders button): a sheet with Look (looks, background, sharper covers, colour of the hour, lyric font, centred or left-aligned, text size, font weight), Weather (match each cover, live weather, rain follows the music, weather, amount, frost, bulge, grain, halation), Lyrics (timing, romanise, double-tap) and App (smoothness, battery saver, small window when leaving, quality, screen on, a health readout).
- **Queue**: swipe the song in the dock up, tap the list button beside it, or tap *Up next* in the full controls. Tap any song to play it (the sheet stays open, and *Undo* goes back). Works when the music app shares its queue with other apps.
- **App shortcuts**: long-press the icon for *All lyrics*, *Journal* or *Look*.
- **Screen readers**: the glass reads out the line being sung and offers the gestures as actions (controls, play/pause, next, previous, all lyrics, settings). With *Remove animations* on in Android's settings, the tilt parallax is off.

Backgrounds: *Poster* (the cover, with a tinted shadow), *Vinyl* (the cover as a turning record's label), *Flow* (soft blobs of the cover's colours, mixed in OKLab so blends stay clean, breathing with each new line), *City lights* (night, with out-of-focus lights in the cover's colours), *Slow pan* (the whole cover, drifting), *Full cover*, *Artist photo* (from Deezer), and *Auto* (picks one per cover). Song changes morph the colours from one cover to the next, with a brief focus pull. Long instrumental breaks clear the glass a little; wiped patches stay beaded with water.

Weather: set it yourself, let each cover pick (*Match each cover*), or follow the sky outside (*Live weather*: your rough location, rounded to about 10 km, sent to [Open-Meteo](https://open-meteo.com), every half hour while the app is open). *Rain follows the music*: heavier when it's loud, a gust on a big beat. It reads only how loud the phone's sound is (Android's Visualizer, not the microphone), though Android lists that under the audio recording permission; nothing is kept or sent.

Turn the phone sideways for landscape: the cover on the left, the lyrics beside it. *Small window when leaving* keeps the lyrics going in picture-in-picture.

Songs with no lyrics show their title and artist under the cover, which comes into focus as the glass clears, with a note (and *Try again*, *Show in English letters* or *Time them* when that would help). A new song changes over in one move: the cover, its colours and the lyrics together, while the frost briefly thickens.

Readability: each line checks how bright and busy the background right behind it is, turns dark on bright spots, and fogs the glass behind it a little over busy ones.

Battery and heat: the glass is a full-screen shader, so it's drawn only as often as needed. In *Balanced* (the default) the screen runs at 60 Hz, the rain redraws 30 times a second, and only moving lines get 60; *Battery* is lighter still, *Smooth* goes up to 120 Hz. Paused, the rain slows and redraws less; after 20 seconds paused and untouched, the glass stops redrawing until you touch it or play. Quality drops a step as soon as the phone starts to warm (Quality: Auto) and comes back once it cools, and the phone's battery saver switches to the lightest settings (unless turned off). The health readout in settings shows the frame rate, its target and the temperature.

With nothing playing, placeholder lyrics loop as a demo; settings then offer test covers (white, black, busy...) for checking readability.

More:
- **Sync lyrics**: for songs whose lyrics aren't timed (or are timed badly), play the song and tap as each line starts (or each word, for words that light up as they're sung). The timing is saved on your phone and used from then on; you can also publish it to LRCLIB so everyone gets it (optional, asked each time, no account).
- **Journal**: songs you've listened to (30 seconds or more), by day, and the lines you've starred. Kept only on the phone.
- **Widget**: cover, song, play/pause, and the current lyric line while Halation is open.
- **Screen saver**: Settings → Display → Screen saver → Halation shows the glass and lyrics while the phone charges.
- **Up next**: in a song's last seconds, what plays next (when the music app shares its queue). Its lyrics and cover are fetched ahead, so it changes over in one go.
- **Looks**: rain runs along gravity when you lean the phone, drops act as little lenses, the word being sung swells as it starts, and bright light gets a warm, film-like halation (adjustable). The glow colour is the cover's signature colour, picked the way Material You picks wallpaper colours.

## Setup
1. Install the APK and open it.
2. Tap **Allow access** and switch Halation on. Android calls this "notification access"; it's the only way an app can see what's playing. Halation only reads the music session (song, cover, position) and never reads your notifications.
3. If the switch is greyed out (Android does this for apps installed outside the Play Store): App info → ⋮ → **Allow restricted settings**, then try again.

No Spotify login is needed. Lyrics come from [LRCLIB](https://lrclib.net), a free, open lyrics database; the song's title, artist, album and length are sent there to find them. Not every song has synced lyrics. Lyrics and covers found are kept on the phone, so each song is looked up once.

*Sharper covers* (on by default, in settings): music apps often hand over a small cover, so Halation asks Apple's iTunes search or Deezer for a full-size copy, sending the song's title, artist and length. Turn it off to send nothing beyond LRCLIB. *Artist photo* sends only the artist's name to Deezer; *Live weather* and *Rain follows the music* are off unless you turn them on, and each asks for its permission first.

Requires Android 13 or newer.

## Build
Needs JDK 17 and Android SDK 35 (point `sdk.dir` in `local.properties` at your SDK).

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest   # lyric parser, colour, sync and romanising tests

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
- app/src/main/java/dev/halation/Backdrop.kt       what's behind the glass (all the background styles, the colour field) and readability measuring
- app/src/main/java/dev/halation/LiveWeather.kt    the sky outside (Open-Meteo), opt-in
- app/src/main/java/dev/halation/MusicPulse.kt     the music's loudness, for rain that follows it (opt-in)
- app/src/main/java/dev/halation/LyricsPages.kt    the whole-song page and the "Wrong lyrics?" picker
- app/src/main/java/dev/halation/RomanWords.kt     usual Roman Urdu / Hindi spellings of common words
- app/src/main/java/dev/halation/ArtFetcher.kt     full-size covers (Apple / Deezer) and artist photos, saved on the phone
- app/src/main/java/dev/halation/Thermal.kt        phone temperature and battery saver → quality level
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
- app/src/main/res/font/                           Unbounded (the app) and the lyric fonts

## License
Code: MIT (see LICENSE).

Exception: `app/src/main/res/raw/rain.agsl` is adapted from "Heartfelt" by Martijn Steinrucken (BigWings),
https://www.shadertoy.com/view/ltffzl, and stays under CC BY-NC-SA 3.0 (attribution, non-commercial, share-alike).

Fonts: Unbounded, Outfit, Playfair Display and Caveat, all SIL Open Font License 1.1 (see licenses/).
