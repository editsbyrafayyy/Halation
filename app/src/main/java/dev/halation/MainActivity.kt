package dev.halation

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.content.res.Configuration
import android.content.Intent
import android.app.PictureInPictureParams
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    /** A page asked for from outside (an app shortcut): "lyrics", "journal" or "settings". The screen clears it. */
    val opening = mutableStateOf<String?>(null)
    /** Shown small, in picture-in-picture. */
    val inPip = mutableStateOf(false)
    /** Shrink into picture-in-picture when you leave the app (the setting is on and music is playing). */
    var pipWanted = false
        set(v) {
            if (field == v) return
            field = v
            runCatching { setPictureInPictureParams(pipParams()) }
        }

    private fun pipParams() = PictureInPictureParams.Builder()
        .setAspectRatio(if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) Rational(4, 3) else Rational(3, 4))
        .setAutoEnterEnabled(pipWanted)
        .setSeamlessResizeEnabled(true)
        .build()

    private fun pageFor(i: Intent?) = when (i?.action) {
        "dev.halation.LYRICS" -> "lyrics"
        "dev.halation.JOURNAL" -> "journal"
        "dev.halation.SETTINGS" -> "settings"
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pageFor(intent)?.let { opening.value = it }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        opening.value = pageFor(intent)

        val agsl = resources.openRawResource(R.raw.rain).bufferedReader().use { it.readText() }
        val fallbackCover = BitmapFactory.decodeResource(resources, R.drawable.cover_night)
        val typeface = resources.getFont(R.font.unbounded)

        setContent { HalationScreen(agsl, fallbackCover, typeface) }
    }

    /** Full screen: status and navigation bars hidden (swipe from an edge to peek). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/**
 * Asks the display to run at (about) `hz`, or clears the request (null).
 * A hint: the system may ignore it.
 */
private fun Activity.preferRefreshRate(hz: Float?) {
    if (hz == null) {
        window.attributes = window.attributes.apply { preferredDisplayModeId = 0 }
        return
    }
    val d = display ?: return
    val now = d.mode
    val best = d.supportedModes
        .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        .minByOrNull { abs(it.refreshRate - hz) } ?: return
    window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
}

private val NIGHT = floatArrayOf(0.7f, 0.76f, 0.98f)
private val DAWN = floatArrayOf(1.1f, 0.98f, 0.8f)
private val DAY = floatArrayOf(1f, 1f, 1f)
private val DUSK = floatArrayOf(1.16f, 0.93f, 0.76f)
private val TONE_HOURS = floatArrayOf(0f, 4.5f, 6.5f, 9f, 16.5f, 18.5f, 21f, 22.5f, 24f)
private val TONES = arrayOf(NIGHT, NIGHT, DAWN, DAY, DAY, DUSK, DUSK, NIGHT, NIGHT)

/**
 * The colour of the hour, as multipliers on the cover's tint: cooler and a
 * little dimmer at night, warm around sunrise and sunset, neutral by day
 * (gliding between them). Null time: neutral.
 */
private fun toneAt(time: LocalTime?, out: FloatArray) {
    if (time == null) { out.fill(1f); return }
    val h = time.hour + time.minute / 60f
    val i = (0 until TONE_HOURS.size - 1).first { h < TONE_HOURS[it + 1] || it == TONE_HOURS.size - 2 }
    val f = smoothstep(TONE_HOURS[i], TONE_HOURS[i + 1], h)
    for (k in 0..2) out[k] = TONES[i][k] + (TONES[i + 1][k] - TONES[i][k]) * f
}

/**
 * Where the lyrics go across the screen: (left edge, width). Portrait: the
 * whole width. Landscape: beside the cover, or centred, never wider than the
 * screen is tall (so the text stays the size it is in portrait).
 */
private fun lyricColumn(w: Int, h: Int, besideCover: Boolean): Pair<Float, Int> {
    if (w <= h) return 0f to w
    return if (besideCover) {
        val cw = minOf(w * 0.46f, h.toFloat())
        (w * 0.5f + (w * 0.46f - cw) / 2f) to cw.toInt()
    } else {
        val cw = minOf(w * 0.64f, h.toFloat())
        ((w - cw) / 2f) to cw.toInt()
    }
}

/** What the sync editor was opened for. */
private class SyncJob(val track: Track, val lines: List<String>, val mine: Boolean, val publishable: Boolean)

/** A held line, and where it was held (for the menu). */
private class Held(val scene: Scene, val line: Int, val text: String, val y: Float)

/** A tap on one side, waiting to see if a second one follows (double-tap to skip 10 s). */
private class PendingTap(val side: Int, val at: Long, val job: Job)

/** Uniform names for the two lyric slots on the glass ("lyric", "lyric2", ...). */
private class SlotUniforms(n: String) {
    val text = "lyric$n"; val glow = "lyricGlow$n"; val shadow = "lyricShadow$n"
    val origin = "lyricOrigin$n"; val size = "lyricSize$n"; val center = "lyricCenter$n"
    val radius = "lyricRadius$n"; val scale = "lyricScale$n"; val bulge = "bulge$n"; val alpha = "lyricAlpha$n"
    val rows = "rowEdges$n"; val sweepRow = "sweepRow$n"; val sweepX = "sweepX$n"
    val ink = "inkMix$n"; val lum = "lineLum$n"; val plate = "plate$n"
    val wordBox = "wordBox$n"; val wordPulse = "wordPulse$n"
}
private val SLOT_UNIFORMS = arrayOf(SlotUniforms(""), SlotUniforms("2"))

/** The glass shader at three levels of detail: frost blur samples, and how much pre-blurred frost. */
private val HAZE_TAPS = arrayOf("8", "4", "1")
private val HAZE_MAP = arrayOf("0.", "0.", "1.")

/** Line transition length, and how early to start it so the line lands as it's sung. */
private const val TRANSITION_MS = 900
// With this easing the line is fully on the glass ~64% of the way through.
private const val LEAD_MS = 575L
private val TRANSITION_EASING = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

/** A new song: cover, colours and lyrics all change over together, on one curve. */
private const val SONG_CHANGE_MS = 1300
private val SONG_EASING = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
/** The same song's lyrics changing (they arrived, were re-timed, a setting): a quick crossfade. */
private const val SOFT_CHANGE_MS = 520
/** No lyrics yet this long after a new song starts: show its title card while looking. */
private const val LOADING_AFTER_MS = 300L
/** How long a new song's cover waits for a sharper copy before changing over anyway. */
private const val HIRES_WAIT_MS = 650L

/** Paused and untouched this long: the glass stops redrawing entirely until touched or played. */
private const val FREEZE_AFTER_MS = 20_000L

/** Touch timings: holding a line, ignoring taps after a panel opens or closes, double taps, undo. */
private const val HOLD_MS = 450L
private const val GUARD_MS = 350L
private const val DOUBLE_TAP_MS = 300L
private const val UNDO_MS = 4500L
/** After browsing (or tapping a line once), how long before the lyrics drift back. */
private const val BROWSE_RETURN_MS = 3000L
private const val ARMED_MS = 4000L

@Composable
fun HalationScreen(agsl: String, fallbackCover: Bitmap, typeface: Typeface, dream: Boolean = false) {
    val host = LocalContext.current as? MainActivity
    // Picture-in-picture and the screen saver: just the glass, no buttons or notes.
    val pip = host?.inPip?.value == true
    val bare = dream || pip
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val player = remember { NowPlaying(context.applicationContext) }
    LifecycleResumeEffect(player) {
        player.refresh()  // also picks up access granted in Settings
        onPauseOrDispose { }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    val settings = remember { AppSettings(context.applicationContext) }
    val thermal = remember { ThermalMonitor(context.applicationContext) }
    LaunchedEffect(thermal) { thermal.run() }
    val sleep = remember { SleepTimer(player) }
    val journal = remember { Journal(context.filesDir) }
    LaunchedEffect(journal) { journal.load() }
    // The sync editor, with the song and lyrics it was opened for (kept even if the music moves on).
    var syncJob by remember { mutableStateOf<SyncJob?>(null) }
    val syncing = syncJob != null
    var showJournal by remember { mutableStateOf(false) }
    var showAllLyrics by remember { mutableStateOf(false) }  // the whole song on one page
    var showQueue by remember { mutableStateOf(false) }      // the music app's queue
    var showPicker by remember { mutableStateOf(false) }     // "Wrong lyrics?"
    val uiFont = remember { FontFamily(typeface) }
    // The lyrics' own font (the rest of the app stays in Unbounded).
    val lyricFace = remember(settings.font) {
        if (settings.font == LyricFont.Unbounded) typeface
        else runCatching { context.resources.getFont(settings.font.res) }.getOrDefault(typeface)
    }
    val lyricWeight = settings.weight.coerceIn(settings.font.minWeight, settings.font.maxWeight)
    val pair = remember { IntArray(2) }

    // Keep the screen awake while music plays (if wanted).
    LaunchedEffect(player.isPlaying, settings.keepAwake) {
        view.keepScreenOn = settings.keepAwake && player.isPlaying
    }

    // ---- Quality and frame rate ----
    // The glass is a full-screen shader: the app's main battery and heat cost.
    // Level 0 = full detail, 1 = lighter, 2 = lightest (automatic: by temperature).
    // Battery saver on (and followed): the lightest pace, and at least "lighter" detail.
    val saving = settings.followSaver && thermal.saver
    val level = when (settings.quality) {
        Quality.Auto -> thermal.level
        Quality.High -> 0
        Quality.Balanced -> 1
        Quality.Low -> 2
    }.let { if (saving) maxOf(it, 1) else it }
    val shaders = remember { arrayOfNulls<RuntimeShader>(3) }
    fun shaderFor(l: Int) = shaders[l] ?: RuntimeShader(
        agsl.replace("HAZE_TAPS", HAZE_TAPS[l]).replace("HAZE_MAP", HAZE_MAP[l])
    ).also { shaders[l] = it }
    // Redraws per second, at rest (just the rain) and while lines move. Paused:
    // slower still. Warm phone: lower. Rates divide 60, so frames come evenly.
    val pace = when {
        saving -> Pace.Saver
        dream && settings.pace == Pace.Smooth -> Pace.Balanced  // the screen saver never needs 120
        else -> settings.pace
    }
    val restFps = run {
        val base = if (player.isPlaying) pace.rest else minOf(pace.rest, 15)
        when (level) { 0 -> base; 1 -> minOf(base, 30); else -> minOf(base, 20) }
    }
    // Moving lines stay at 60 even when warm: they move for a moment at a time, so
    // they cost little, and at 30 they look like lag. (The always-on rain is what's capped.)
    val motionFps = if (level >= 1) minOf(pace.motion, 60) else pace.motion
    // The display itself: 60 Hz unless Smooth (a 120 Hz screen costs power even
    // when the app draws less often).
    val wantHz = if (pace == Pace.Smooth) 120f else 60f
    LaunchedEffect(wantHz) { (context as? Activity)?.preferRefreshRate(wantHz) }

    // ---- Touches: wake the dock, keep the glass from freezing ----
    val lastTouch = remember { longArrayOf(SystemClock.uptimeMillis(), 0L) }  // last press, last finger movement
    var touches by remember { mutableIntStateOf(0) }
    fun markTouch() { lastTouch[0] = SystemClock.uptimeMillis(); touches++ }
    var dockAwake by remember { mutableStateOf(true) }
    LaunchedEffect(touches, player.isPlaying) {
        dockAwake = true
        if (player.isPlaying) { delay(4000); dockAwake = false }
    }

    var showTuning by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(false) }
    var controlsTouched by remember { mutableIntStateOf(0) }
    LaunchedEffect(showControls, controlsTouched) { if (showControls) { delay(6000); showControls = false } }
    var held by remember { mutableStateOf<Held?>(null) }  // the line menu
    // Right after a panel opens or closes, taps on the glass are ignored for a
    // moment: the second tap of a quick double tap shouldn't do something else.
    val guardUntil = remember { longArrayOf(0L) }
    LaunchedEffect(showControls, showTuning, showJournal, showAllLyrics, showPicker, showQueue, syncing, held != null) {
        guardUntil[0] = SystemClock.uptimeMillis() + GUARD_MS
    }

    // ---- Undo: the last seek, skip or removal can be taken back for a few seconds ----
    var undo by remember { mutableStateOf<Undo?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(UNDO_MS); undo = null } }

    val track = player.track
    LaunchedEffect(track?.key, player.isPlaying) {
        val t = track ?: return@LaunchedEffect
        if (!player.isPlaying) return@LaunchedEffect
        delay(30_000)
        journal.recordPlay(t)
    }
    val songOffset = settings.offsetFor(track?.key)
    val currentOffset by rememberUpdatedState(songOffset)

    // Test covers (only while nothing is playing).
    var testCover by remember { mutableIntStateOf(-1) }
    val testArt = remember(testCover) { if (testCover >= 0) TestCovers.make(testCover) else null }
    // Which song (or demo) the glass should be showing.
    val sceneKey = track?.key ?: "demo$testCover"

    // ---- Lyrics for the current song (cached per song; network failures retry next time) ----
    val lyricsCache = remember { mutableMapOf<String, LyricsResult>() }
    val romanize = settings.romanize
    var lyricsVersion by remember { mutableIntStateOf(0) }  // bumps after the sync editor saves, or "Try again"
    val lyricsKey = track?.let { it.key + if (romanize) "|r" else "" }
    // Tagged with the song they're for, so a new song never briefly gets the last one's.
    val lyricsState by produceState<Pair<String, LyricsResult>?>(null, lyricsKey, lyricsVersion) {
        val t = track ?: return@produceState
        val k = lyricsKey ?: return@produceState
        if (value?.first == k) value = null  // looking again
        val r = lyricsCache[k] ?: LrcLib.find(t, romanize, context.cacheDir, context.filesDir)
            .also { if (it != LyricsResult.Failed) lyricsCache[k] = it }
        value = k to r
    }
    val lyrics = lyricsState?.takeIf { it.first == lyricsKey }?.second

    // The next song in the queue: look its lyrics (and cover) up now, so they're there the moment it starts.
    LaunchedEffect(player.nextTitle, player.nextArtist) {
        val title = player.nextTitle ?: return@LaunchedEffect
        val artist = player.nextArtist ?: return@LaunchedEffect
        delay(1500)
        LrcLib.prefetch(title, artist)
        // Its cover too (and the artist's photo, if that's the background), so the change happens in one go.
        if (settings.sharperCovers) ArtFetcher.prefetch(title, artist)
        if (settings.backdrop == BackdropStyle.Artist) ArtFetcher.artistPhoto(artist, context.cacheDir)
    }

    // A new song: for a moment the last song's lines stay on the glass (if the
    // new lyrics come quickly, it changes straight to them, once); after that,
    // the title card shows while we look.
    var lateKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(track?.key) { delay(LOADING_AFTER_MS); lateKey = track?.key }

    var scene by remember { mutableStateOf<Scene?>(null) }  // what's on the glass now
    val waiting = track != null && lyrics == null && lateKey != track.key && scene != null
    val script: Script? = remember(player.hasAccess, track?.key, lyrics, waiting, romanize) {
        // The title card: shown while lyrics load, when there are none, and as the intro.
        val heading = track?.let { titleCard(it.title, it.artist, it.album) }
        when {
            track == null -> Script(
                PLACEHOLDER_LYRICS, null, loop = true,
                status = if (player.hasAccess) "Play something on Spotify" else null,
            )
            waiting -> null
            else -> when (val r = lyrics) {
                null -> Script(listOf(heading!!), null, false, "Finding lyrics…", loading = true)
                is LyricsResult.Synced -> {
                    val t = buildTimeline(track.title, r.lyrics)
                    val lines: List<CharSequence> =
                        if (t.hasIntro) listOf(heading!!) + t.lines.drop(1) else t.lines
                    Script(lines, t.times, false, r.note, t.words, t.ends)
                }
                is LyricsResult.Plain -> Script(
                    r.lines, evenly(r.lines.size, track.durationMs), false,
                    r.note ?: "Not synced yet", action = if (r.note == null) StatusAction.Sync else null,
                )
                LyricsResult.Instrumental -> Script(listOf(heading!!), null, false, "Instrumental")
                LyricsResult.NotLatin -> Script(
                    listOf(heading!!), null, false, "No lyrics in English letters",
                    action = if (!romanize) StatusAction.Romanize else null,
                )
                LyricsResult.NotFound -> Script(listOf(heading!!), null, false, "No lyrics found", action = StatusAction.Search)
                LyricsResult.Failed -> Script(
                    listOf(heading!!), null, false, "Couldn't reach the lyrics service", action = StatusAction.Retry,
                )
            }
        }
    }

    // ---- Screen, textures ----
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val poster = remember(screen) {
        if (screen.width > 0) Backdrop.posterRect(screen.width.toFloat(), screen.height.toFloat()) else null
    }
    // Will this song show its cover as a poster? Then its lyrics sit a bit lower, and its title card under it.
    // (Auto picks per cover: decided from the music app's copy, so a sharper copy arriving later can't change it.)
    val layoutArt = if (track != null) track.art else testArt ?: fallbackCover
    val styleNow = remember(settings.backdrop, layoutArt) {
        layoutArt?.let { Backdrop.effectiveStyle(it, settings.backdrop) }
            ?: if (settings.backdrop == BackdropStyle.Auto) BackdropStyle.Poster else settings.backdrop
    }
    val posterLayout = styleNow.framed
    val noiseTile by produceState<BitmapShader?>(null) {
        value = withContext(Dispatchers.Default) { FrostTextures.noiseTile() }
    }
    val frostMap by produceState<BitmapShader?>(null, screen) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            FrostTextures.patches(screen.width, screen.height)
        }
    }
    val brushPx = with(density) { 56.dp.toPx() }
    val wipe = remember(screen) {
        if (screen.width > 0) GlassWipe(screen.width, screen.height, brushPx) else null
    }

    /** The line that should be on the glass for a script right now. */
    fun lineFor(sc: Script, key: String): Int {
        val times = sc.times ?: return 0
        if (sc.loop || player.track?.key != key) return 0
        val r = times.binarySearch(player.positionMs() + LEAD_MS - currentOffset)
        return (if (r >= 0) r else -r - 2).coerceAtLeast(0)
    }

    // The sheet for the script, laid out off the main thread, with the lines
    // it opens on already rendered: it arrives whole, never in pieces.
    val built by produceState<Scene?>(
        null, screen, script, lyricFace, lyricWeight, settings.textScale, settings.leftAlign, posterLayout, sceneKey,
    ) {
        val sc = script ?: return@produceState
        if (screen.width == 0) return@produceState
        val w = screen.width
        val h = screen.height
        val key = sceneKey
        val start = lineFor(sc, key)
        val pr = poster
        val inPoster = posterLayout && pr != null
        val col = lyricColumn(w, h, inPoster)
        val stacked = inPoster && w <= h  // portrait: lyrics under the poster (landscape: beside it)
        value = withContext(Dispatchers.Default) {
            val focus = if (stacked) maxOf(h * 0.45f, pr!!.bottom + h * 0.14f) else h * if (w > h) 0.5f else 0.45f
            val cardTop = if (stacked) pr!!.bottom + h * 0.04f else null
            val s = LyricSheet(
                sc.lines, col.second, h, lyricFace, lyricWeight, sc.loop, settings.textScale, focus, cardTop,
                settings.leftAlign, x0 = col.first,
            )
            for (k in listOf(start, start + 1, start - 1)) s.prepare(k, front = true)
            for (k in listOf(start + 2, start - 2, start + 3, start - 3)) s.prepare(k, front = false)
            Scene(s, sc, key)
        }
    }

    // ---- Covers: the background for each song, made off the main thread ----
    var artInfo by remember { mutableStateOf("") }
    // Which picture the app sent (not just whether): apps sometimes send the last
    // song's cover with the new song, then the right one a moment later.
    val artSig = remember(track?.art) { track?.art?.let(ArtFetcher::signature) }
    val builtBackdrop by produceState<Backdrop?>(
        null, sceneKey, screen, styleNow, settings.sharperCovers, artSig,
    ) {
        if (screen.width == 0) return@produceState
        val w = screen.width
        val h = screen.height
        val style = styleNow
        val key = sceneKey
        suspend fun make(b: Bitmap, placeholder: Boolean = false, photo: Boolean = false) =
            withContext(Dispatchers.Default) { Backdrop(b, w, h, style, key, placeholder, photo, artSig) }
        val t = track
        if (t == null) {
            val a = testArt ?: fallbackCover
            artInfo = "${a.width}×${a.height} (${if (testArt != null) "test" else "fallback"})"
            value = make(a)
            return@produceState
        }
        // No picture in the update, but an address for one on the phone: read it from there.
        val small = t.art ?: ArtFetcher.local(context, t.artUri)
        // A sharper copy, if it comes quickly: then the cover changes once, not twice.
        val fetch = if (settings.sharperCovers) async { ArtFetcher.find(t, small, context.cacheDir) } else null
        val quick = fetch?.let { withTimeoutOrNull(HIRES_WAIT_MS) { it.await() } }
        val first = quick?.bitmap ?: small
        artInfo = first?.let { "${it.width}×${it.height} (${quick?.source ?: player.source ?: "app"})" } ?: "none yet"
        value = make(first ?: fallbackCover, placeholder = first == null)
        if (quick == null && fetch != null) {
            var hi = fetch.await()
            // Nothing at all to show (no cover from the app, the lookup failed, a bad
            // connection?): try again a couple of times while the song plays.
            var tries = 0
            while (hi == null && small == null && tries < 3) {
                delay(listOf(8_000L, 20_000L, 45_000L)[tries++])
                artInfo = "none yet (try ${tries + 1})"
                hi = ArtFetcher.find(t, null, context.cacheDir)
            }
            if (hi == null) {
                if (small == null) artInfo = "none found"
                return@produceState
            }
            artInfo = "${hi.bitmap.width}×${hi.bitmap.height} (${hi.source})"
            value = make(hi.bitmap)  // the same picture, sharper: swaps in without a fade
        }
        // Artist photo: the cover drifts until the photo arrives, then fades to it.
        if (style == BackdropStyle.Artist) {
            val photo = ArtFetcher.artistPhoto(t.artist, context.cacheDir) ?: return@produceState
            artInfo += " · artist photo ${photo.width}×${photo.height}"
            value = make(photo, photo = true)
        }
    }

    // ---- Which line is current, and moving to it ----
    var targetLine by remember { mutableIntStateOf(0) }
    val pos = remember { Tween(0f) }
    // Browsing: a vertical swipe scrolls the lyrics by hand (in lines);
    // a few seconds after letting go they drift back to the current line.
    var browse by remember { mutableFloatStateOf(0f) }
    var browseReturn by remember { mutableStateOf<Job?>(null) }
    var armed by remember { mutableIntStateOf(-1) }  // tapped once while browsing: tap again to play from it
    val armedAt = remember { longArrayOf(0L) }
    var pinch by remember { mutableFloatStateOf(1f) }  // the text size preview while pinching
    fun shownPos(s: LyricSheet): Float {
        val p = pos.value + browse
        return if (s.loop) p else p.coerceIn(0f, (s.size - 1).toFloat())
    }

    // ---- Changing scenes: one song to the next, or lyrics arriving ----
    var oldScene by remember { mutableStateOf<Scene?>(null) }  // leaving, during a change
    val oldPos = remember { floatArrayOf(0f) }
    val oldBase = remember { floatArrayOf(1f, 0f, 1f) }  // how visible it was, its drift, its zoom, as it began to leave
    val sceneMix = remember { Tween(1f) }                // 0 = all old .. 1 = all new
    var songChange by remember { mutableStateOf(false) }
    var continuity by remember { mutableStateOf(false) } // the same line in both (the title card): it just stays
    val leaving = remember { Tween(0f) }                 // skip pressed: the lines start to go right away
    val dip = remember { Tween(0f) }                     // a big jump in the song: lines blink out and back
    val surge = remember { Animatable(0f) }              // a new song: the weather picks up, then settles

    var shownBackdrop by remember { mutableStateOf<Backdrop?>(null) }
    var previousBackdrop by remember { mutableStateOf<Backdrop?>(null) }
    val backdropFade = remember { Tween(1f) }
    val fallbackGrade = remember { Grade.of(fallbackCover) }
    var gradeFrom by remember { mutableStateOf(fallbackGrade) }
    /** The colours right now (part-way between two covers during a change). */
    fun gradeNow(): Grade = shownBackdrop?.let { mix(gradeFrom, it.grade, backdropFade.value) } ?: fallbackGrade

    val jobs = remember { arrayOfNulls<Job>(2) }        // the running cover fade, scene mix
    // A new song started: a chance to wind the clock back (see the frame loop).
    val clockReset = remember { BooleanArray(1) }
    val requested = remember { arrayOfNulls<Any>(2) }   // the scene and cover last asked for
    val placed = remember { arrayOfNulls<Scene>(1) }

    fun showBackdrop(nb: Backdrop, ms: Int, easing: Easing) {
        val cur = shownBackdrop
        if (cur != null && cur.key == nb.key && cur.style == nb.style && cur.placeholder == nb.placeholder &&
            cur.artistPhoto == nb.artistPhoto && cur.picture == nb.picture
        ) {
            shownBackdrop = nb  // the same picture, just sharper: any running fade carries on
            return
        }
        jobs[0]?.cancel()
        gradeFrom = gradeNow()  // the colours carry on from where they are: nothing jumps
        // Interrupted part-way? Whichever picture shows more stays underneath.
        if (!(previousBackdrop != null && backdropFade.value < 0.5f)) previousBackdrop = cur
        // All in this frame: the new cover never shows before its fade starts.
        shownBackdrop = nb
        backdropFade.snap(if (cur == null) 1f else 0f)
        if (cur != null) jobs[0] = backdropFade.launchTo(scope, 1f, tween(ms, easing = easing)) { previousBackdrop = null }
        else previousBackdrop = null
    }

    val look = remember { FloatArray(4) }
    /** How visible the old and new scenes are and how far they've drifted: [old a, old dy, new a, new dy]. */
    fun lookNow(h: Float, out: FloatArray) {
        val base = (1f - dip.value) * (1f - 0.55f * leaving.value)
        val leaveDy = -h * 0.012f * leaving.value
        if (oldScene != null) {
            mixLook(sceneMix.value, songChange, h, out)
            out[0] *= oldBase[0]; out[1] += oldBase[1]
            out[2] *= base; out[3] += leaveDy
        } else {
            out[0] = 0f; out[1] = 0f; out[2] = base; out[3] = leaveDy
        }
    }

    /** True if both scenes show the same line in the same place (the title card, as the lyrics arrive). */
    fun sameFront(a: Scene, b: Scene, bLine: Int): Boolean {
        val pa = shownPos(a.sheet)
        val i = a.sheet.frontIndex(pa)
        val ta = a.script.lines.getOrNull(i)?.toString() ?: return false
        if (ta != b.script.lines.getOrNull(bLine)?.toString()) return false
        if (abs(a.sheet.focusY(pa) - b.sheet.focusY(bLine.toFloat())) > 2f) return false
        val ha = a.sheet.lineHeight(i) * pinch
        val hb = b.sheet.lineHeight(bLine).toFloat()
        return abs(ha - hb) <= hb * 0.04f
    }

    /**
     * Puts a new scene on the glass, the current one leaving. Everything is
     * set at once, in this frame (nothing suspends), so no frame ever shows
     * half the switch.
     */
    fun showScene(ns: Scene, song: Boolean) {
        val cur = scene
        val h = screen.height.toFloat()
        val start = lineFor(ns.script, ns.key)
        var isSong = song
        if (cur != null) {
            lookNow(h, look)
            val curVisible = look[2]
            val leavingNow = oldScene
            val oldVisible = if (leavingNow != null) look[0] else 0f
            if (leavingNow == null || curVisible >= oldVisible) {
                oldPos[0] = shownPos(cur.sheet)
                oldBase[0] = curVisible; oldBase[1] = look[3]; oldBase[2] = pinch
                continuity = !song && sameFront(cur, ns, start)
                oldScene = cur
            } else {
                // Interrupted, and the one already leaving still shows more: it carries on leaving.
                oldBase[0] = oldVisible; oldBase[1] = look[1]
                continuity = false
                isSong = song || leavingNow.key != ns.key
            }
        }
        songChange = isSong
        if (isSong) clockReset[0] = true
        targetLine = start
        browseReturn?.cancel(); browse = 0f; armed = -1
        pinch = 1f
        pos.snap(start.toFloat())
        leaving.snap(0f)
        dip.snap(0f)
        sceneMix.snap(if (cur == null) 1f else 0f)
        scene = ns
        placed[0] = ns
        jobs[1]?.cancel()
        if (cur == null) { oldScene = null; return }
        val spec = if (isSong) tween<Float>(SONG_CHANGE_MS, easing = SONG_EASING) else tween(SOFT_CHANGE_MS, easing = LinearOutSlowInEasing)
        jobs[1] = sceneMix.launchTo(scope, 1f, spec) { oldScene = null }
    }

    // Both the lyrics and the cover for a song are ready: change over to them.
    // A new song changes everything together, on one curve.
    LaunchedEffect(built, builtBackdrop) {
        val ns = built ?: return@LaunchedEffect
        val nb = builtBackdrop ?: return@LaunchedEffect
        if (ns.key != nb.key) return@LaunchedEffect  // one of them is still being made for this song
        val sheetNew = ns !== requested[0]
        val backNew = nb !== requested[1]
        if (!sheetNew && !backNew) return@LaunchedEffect
        val song = (requested[0] as Scene?)?.key.let { it != null && it != ns.key }
        requested[0] = ns
        requested[1] = nb
        if (song) {
            showBackdrop(nb, SONG_CHANGE_MS, SONG_EASING)
            showScene(ns, song = true)
            scope.launch {
                surge.animateTo(1f, tween(500))
                surge.animateTo(0f, tween(3000, easing = LinearOutSlowInEasing))
            }
        } else {
            if (backNew) showBackdrop(nb, 1400, LinearOutSlowInEasing)
            if (sheetNew) showScene(ns, song = false)
        }
    }

    // Move to the current line: glide for nearby lines; for a big jump, blink out and back.
    LaunchedEffect(targetLine, scene) {
        val sc = scene ?: return@LaunchedEffect
        if (sc !== placed[0]) return@LaunchedEffect  // still being placed
        val target = targetLine.toFloat()
        if (abs(target - pos.value) > 3f) {
            try {
                dip.animateTo(1f, tween(160))
            } finally {
                if (scene === sc) pos.snap(target)  // (unless a new scene took over meanwhile)
            }
            dip.animateTo(0f, tween(300))
        } else {
            if (dip.value > 0f) launch { dip.animateTo(0f, tween(300)) }
            pos.animateTo(target, tween(TRANSITION_MS, easing = TRANSITION_EASING))
        }
    }
    // The idle demo advances on a timer.
    LaunchedEffect(scene) {
        held = held?.takeIf { it.scene === scene }
        if (scene?.script?.loop != true) return@LaunchedEffect
        while (true) { delay(3800); targetLine++ }
    }

    val focusLine by remember { derivedStateOf { scene?.let { it.sheet.frontIndex(shownPos(it.sheet)) } ?: 0 } }

    // Render the images of the lines around the one in focus.
    LaunchedEffect(scene, focusLine) {
        val s = scene?.sheet ?: return@LaunchedEffect
        val t = focusLine
        withContext(Dispatchers.Default) {
            // Nearest first: the focused line and the next matter most.
            for (k in listOf(t, t + 1, t - 1, t + 2, t - 2, t + 3, t - 3, t + 4, t - 4)) {
                s.prepare(k, front = k in t - 1..t + 1)
            }
        }
        s.keepOnly(t - 1..t + 1, t - 5..t + 5)
    }

    // No lyrics to read: the cover comes into focus (the glass over it clears).
    // During a song's intro, a little.
    val clear = remember { Animatable(0f) }
    val clearTarget = scene?.let { sc ->
        when {
            sc.script.loading -> 0f
            sc.sheet.cardOnly -> 1f
            !sc.script.loop && sc.sheet.isCard(focusLine) -> 0.5f
            // A long instrumental break: the glass clears a little while the music plays on.
            !sc.script.loop && sc.script.lines.getOrNull(focusLine)?.toString() == GAP_DOTS && run {
                val times = sc.script.times
                val from = times?.getOrNull(focusLine)
                val to = times?.getOrNull(focusLine + 1)
                from != null && to != null && to - from >= 8000
            } -> 0.45f
            else -> 0f
        }
    } ?: 0f
    LaunchedEffect(clearTarget) {
        val rising = clearTarget > clear.value
        if (rising) delay(600)
        clear.animateTo(clearTarget, tween(if (rising) 1800 else 900))
    }

    // Readability, per line: how bright/busy the background is right behind it
    // decides light vs dark text and how much the glass fogs behind it.
    // Smoothed, so a line never flickers between the two.
    val measured = remember { FloatArray(2) }
    val slotInk = remember { FloatArray(2) }
    val slotPlate = remember { FloatArray(2) }
    val slotLum = remember { FloatArray(2) }
    val slotLine = remember { intArrayOf(-1, -1) }
    val slotOwner = remember { arrayOfNulls<LyricSheet>(2) }
    // The word being sung per slot, and its box (for the swell as it starts).
    val slotWord = remember { intArrayOf(-1, -1) }
    val wordBoxes = remember { arrayOf(FloatArray(4), FloatArray(4)) }

    // ---- Weather: from the settings, or matched to the cover, or the sky outside ----
    var sky by remember { mutableStateOf<LiveWeather.Sky?>(null) }
    LaunchedEffect(settings.liveWeather) {
        if (!settings.liveWeather) { sky = null; return@LaunchedEffect }
        while (true) {
            LiveWeather.now(context)?.let { sky = it }
            delay(30 * 60_000L)  // the weather doesn't change much faster than that
        }
    }
    val weatherNow = run {
        val cover = if (settings.autoLook) shownBackdrop?.suggested else null
        val outside = sky
        Look(
            weather = outside?.weather ?: cover?.weather ?: settings.weather,
            intensity = outside?.intensity ?: cover?.intensity ?: settings.intensity,
            frost = cover?.frost ?: settings.frost,
            lightning = outside?.lightning ?: cover?.lightning ?: settings.lightning,
        )
    }
    // Changes of amount ease in (a new cover's weather settles over a few seconds).
    val rainAmount = animateFloatAsState(weatherNow.intensity, tween(2500), label = "rain")
    val frostAmount = animateFloatAsState(weatherNow.frost, tween(2500), label = "frost")

    // The time of day tints everything a little (cooler at night, warm at sunrise and sunset).
    val dayTone = remember { floatArrayOf(1f, 1f, 1f) }
    LaunchedEffect(settings.dayTone) {
        while (true) {
            toneAt(if (settings.dayTone) LocalTime.now() else null, dayTone)
            delay(60_000)
        }
    }

    // ---- Weather: lightning (Storm), a double flicker every so often ----
    val flash = remember { Animatable(0f) }
    LaunchedEffect(weatherNow.lightning, weatherNow.weather) {
        flash.snapTo(0f)
        if (!weatherNow.lightning || weatherNow.weather != Weather.Rain) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(6000, 16000))
            flash.animateTo(1f, tween(40))
            flash.animateTo(0.2f, tween(90))
            flash.animateTo(0.75f, tween(50))
            flash.animateTo(0f, tween(1100, easing = LinearOutSlowInEasing))
        }
    }

    val tilt = rememberTilt()
    val pulse = rememberMusicPulse(context, settings.musicRain)
    // "Remove animations" is on in the phone's settings: no tilt parallax.
    val still = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val tiltK = if (still) 0f else 1f

    // ---- Frame loop: clock, FPS, springs, wipes, and following the song position ----
    // This is the one place that decides when the glass redraws: the clock
    // (`time`) and `motionTick` only change on frames it chooses to draw.
    var time by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(0) }
    var motionTick by remember { mutableIntStateOf(0) }
    var hitches by remember { mutableIntStateOf(0) }  // frames that came late last second, while moving
    val openedAt = remember { SystemClock.elapsedRealtime() }
    val rates by rememberUpdatedState(IntArray(2).also { it[0] = restFps; it[1] = motionFps })
    val playingNow by rememberUpdatedState(player.isPlaying)
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var last = start
        var lastDraw = start
        var windowStart = start
        var frames = 0
        var asked = Float.NaN
        var world = 0f    // the world's clock: slows down while paused
        var speed = 1f
        var wasMoving = false
        var late = 0
        while (true) {
            val now = withFrameNanos { it }
            val real = ((now - last) / 1e9f).coerceAtMost(0.25f)
            // Late frames while moving (when no frame was skipped on purpose): real stutter.
            if (wasMoving && real > 2.2f / rates[1]) late++
            // After an hour or so, wind the clock back during a song change (hidden by the
            // frost thickening): very large times lose precision in the shader's maths.
            if (clockReset[0]) {
                clockReset[0] = false
                if (world > 3600f) world %= 600f
            }
            val dt = real.coerceAtMost(1f / 20f)  // springs: steady steps
            last = now

            // Follow the song, but only with that song's own lyrics (not the
            // last song's, still showing for a moment after a change).
            val sc = scene
            val times = sc?.script?.times
            if (sc != null && times != null && !sc.script.loop && sc.key == player.track?.key) {
                val r = times.binarySearch(player.positionMs() + LEAD_MS - currentOffset)
                val line = (if (r >= 0) r else -r - 2).coerceAtLeast(0)
                if (line != targetLine) targetLine = line
            }
            val moving = sc?.sheet?.let { it.step(shownPos(it), dt) } == true || pos.isRunning ||
                sceneMix.isRunning || dip.isRunning || leaving.isRunning || backdropFade.isRunning ||
                SystemClock.uptimeMillis() - lastTouch[1] < 400

            // Paused, the rain slows to a drift (over a second or two) and picks up again on play.
            // (Following the music: loud passages hurry it along a little.)
            speed += ((if (playingNow) 1f + pulse.level * 0.35f else 0.3f) - speed) * (1f - exp(-real * 1.6f))
            world += real * speed

            // Paused and untouched for a while: stop redrawing altogether.
            val frozen = !playingNow && !moving &&
                SystemClock.uptimeMillis() - lastTouch[0] > FREEZE_AFTER_MS
            val rate = if (moving) rates[1] else rates[0]
            // (Some slack, so 30 on a 60 Hz display really is every other frame.)
            val interval = 1_000_000_000L / rate
            if (!frozen && now - lastDraw >= interval * 9 / 10) {
                lastDraw = now
                time = world
                if (moving) motionTick++
                wipe?.update(SystemClock.uptimeMillis())
                frames++
            }
            // Tell the display what we need (Android 15+).
            if (Build.VERSION.SDK_INT >= 35) {
                val want = rate.toFloat()
                if (want != asked) { view.requestedFrameRate = want; asked = want }
            }
            if (now - windowStart >= 1_000_000_000L) {
                fps = frames; frames = 0; windowStart = now
                hitches = late; late = 0
            }
            wasMoving = moving && !frozen
            // Between frames at rest, sleep instead of waking at every screen
            // refresh; frozen, check back a few times a second.
            if (frozen) delay(250)
            else if (!moving) {
                val wait = (lastDraw + interval - now) / 1_000_000L - 8
                if (wait > 2) delay(wait)
            }
        }
    }

    /** 0..1: a line has just started (the colour field breathes with the song). */
    fun lineEnergy(): Float {
        val sc = scene ?: return 0f
        val times = sc.script.times ?: return 0f
        if (!player.isPlaying || sc.script.loop || sc.key != player.track?.key) return 0f
        val start = times.getOrNull(targetLine) ?: return 0f
        val since = (player.positionMs() - currentOffset - start).toFloat()
        return if (since < 0f) 0f else exp(-since / 1100f) * smoothstep(0f, 160f, since)
    }

    // Near the end of a song with something queued: show what's next. Checked
    // rarely until the end is near (not every frame).
    var upNext by remember { mutableStateOf(false) }
    LaunchedEffect(track?.key, player.isPlaying, player.nextTitle) {
        upNext = false
        val t = track ?: return@LaunchedEffect
        if (!player.isPlaying || player.nextTitle == null || t.durationMs <= 0) return@LaunchedEffect
        while (true) {
            val left = t.durationMs - player.positionMs()
            upNext = left in 1500..14000
            delay(if (left > 18000) (left - 15000).coerceAtMost(20_000) else 400)
        }
    }

    // ---- Actions (each can be undone for a few seconds) ----

    fun seekWithUndo(to: Long, label: String) {
        val from = player.positionMs()
        val at = SystemClock.uptimeMillis()
        val playing = player.isPlaying
        val key = player.track?.key
        player.seekTo(to.coerceAtLeast(0))
        undo = Undo(label) {
            if (player.track?.key == key) player.seekTo(from + if (playing) SystemClock.uptimeMillis() - at else 0L)
        }
    }

    /** A song picked from the queue. Undo goes back to the song before, where it was. */
    fun playFromQueue(e: NowPlaying.QueueEntry) {
        val t = player.track ?: return
        val back = player.activeQueueId
        val from = player.positionMs()
        scope.launch {
            leaving.animateTo(1f, tween(260))
            delay(1600)
            if (scene?.key == t.key) leaving.animateTo(0f, tween(400))
        }
        player.playQueueItem(e.id)
        undo = Undo("Playing ${e.title.ifBlank { "song" }}") {
            if (back < 0) return@Undo
            scope.launch {
                player.playQueueItem(back)
                withTimeoutOrNull(4000) { snapshotFlow { player.track?.key }.first { it == t.key } } ?: return@launch
                delay(200)
                player.seekTo(from)
            }
        }
    }

    /** Next/previous. The lines start to leave the moment it's pressed. */
    fun skip(next: Boolean) {
        val t = player.track ?: return
        val from = player.positionMs()
        val at = SystemClock.uptimeMillis()
        val restart = !next && from > 3000  // "previous" this far in restarts the song
        if (!restart) scope.launch {
            leaving.animateTo(1f, tween(260))
            delay(1600)
            // Still the same song (the music app didn't move on): bring the lines back.
            if (scene?.key == t.key) leaving.animateTo(0f, tween(400))
        }
        if (next) player.next() else player.previous()
        undo = Undo(if (next) "Skipped" else if (restart) "Restarted" else "Previous song") {
            if (player.track?.key == t.key) {
                player.seekTo(from + if (player.isPlaying) SystemClock.uptimeMillis() - at else 0L)
                return@Undo
            }
            scope.launch {
                if (next) {
                    // At the start of a song, "previous" goes back one.
                    if (player.positionMs() > 2500) { player.seekTo(0); delay(250) }
                    player.previous()
                } else player.next()
                // Back where it was, once the music app has switched.
                withTimeoutOrNull(4000) { snapshotFlow { player.track?.key }.first { it == t.key } } ?: return@launch
                delay(200)
                player.seekTo(from)
            }
        }
    }

    fun toggleStar(t: Track, line: String) {
        val existing = journal.stars.firstOrNull { it.key == t.key && it.line == line }
        if (existing != null) {
            journal.remove(existing)
            undo = Undo("Star removed") { journal.restore(existing) }
        } else {
            journal.toggleStar(t, line)
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
    }

    fun shareText(line: String) {
        scope.launch {
            ShareCard.share(context, shownBackdrop, screen.width, screen.height, line, player.track, lyricFace, lyricWeight)
        }
    }

    /** Shares a starred line, over its own song's cover when it's saved on the phone. */
    fun shareStar(star: Journal.Star) {
        scope.launch {
            val bd = if (star.key == track?.key) shownBackdrop else withContext(Dispatchers.IO) {
                ArtFetcher.cached(star.key, context.cacheDir)?.let {
                    Backdrop(it, screen.width, screen.height, settings.backdrop, star.key)
                }
            }
            ShareCard.share(
                context, bd, screen.width, screen.height, star.line,
                Track(star.title, star.artist, "", 0, null), lyricFace, lyricWeight,
            )
        }
    }

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Lyric", text))
    }

    /** Plays the song from line `i` (a touch early, so the first word is heard). */
    fun playFrom(sc: Scene, i: Int) {
        val times = sc.script.times ?: return
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        val shown = shownPos(sc.sheet)
        seekWithUndo(times[i] + currentOffset - 250, "Playing from ${clockText(times[i])}")
        browseReturn?.cancel()
        browse = 0f
        armed = -1
        pos.snap(shown)  // glide on from where the view is now
    }

    fun returnFromBrowse(after: Long = BROWSE_RETURN_MS) {
        browseReturn?.cancel()
        browseReturn = scope.launch {
            delay(after)
            armed = -1
            animate(browse, 0f, animationSpec = tween(800, easing = TRANSITION_EASING)) { v, _ -> browse = v }
        }
    }

    fun closeMenu() {
        held = null
        if (abs(browse) > 0.05f) returnFromBrowse()
    }

    // What the sync editor works on: the lyric text we have for this song.
    val syncLines: List<String>? = when (val r = lyrics) {
        is LyricsResult.Synced -> r.lyrics.lines
        is LyricsResult.Plain -> r.lines
        else -> null
    }?.takeIf { it.isNotEmpty() }
    val syncPublishable = when (val r = lyrics) {
        is LyricsResult.Synced -> !r.romanized
        is LyricsResult.Plain -> !r.romanized
        else -> false
    }
    fun openSync() {
        val t = player.track ?: return
        val lines = syncLines ?: return
        syncJob = SyncJob(t, lines, (lyrics as? LyricsResult.Synced)?.mine == true, syncPublishable)
    }

    fun statusAction(a: StatusAction) {
        val t = player.track ?: return
        when (a) {
            StatusAction.Retry -> {
                lyricsKey?.let(lyricsCache::remove)
                LrcLib.forget(t, romanize, context.cacheDir)
                lyricsVersion++
            }
            StatusAction.Romanize -> settings.romanize = true
            StatusAction.Sync -> openSync()
            StatusAction.Search -> showPicker = true
        }
    }

    /** "Wrong lyrics?": use this version for the song from now on. */
    fun pickLyrics(c: LrcLib.Candidate) {
        val t = player.track ?: return
        showPicker = false
        showAllLyrics = false
        scope.launch {
            withContext(Dispatchers.IO) { LrcLib.choose(t, c, context.filesDir, context.cacheDir) }
            lyricsCache.clear()
            lyricsVersion++
        }
    }

    fun automaticLyrics() {
        val t = player.track ?: return
        showPicker = false
        scope.launch {
            withContext(Dispatchers.IO) { LrcLib.clearChoice(t, context.filesDir, context.cacheDir) }
            lyricsCache.clear()
            lyricsVersion++
        }
    }

    /** The lyric sung at song time `ms` (for the scrubber's preview). */
    fun lyricAt(ms: Long): String? {
        val sc = scene ?: return null
        val times = sc.script.times ?: return null
        if (sc.script.loop || sc.key != player.track?.key) return null
        val r = times.binarySearch(ms - currentOffset)
        val l = sc.script.lines.getOrNull(if (r >= 0) r else -r - 2) ?: return null
        return l.toString().takeIf { !isTitleCard(l) && it != GAP_DOTS }
    }

    // ---- Touches on the glass ----
    var ringAt by remember { mutableStateOf<Offset?>(null) }
    val ringProgress = remember { Animatable(0f) }
    val pendingTap = remember { arrayOfNulls<PendingTap>(1) }
    var bubble by remember { mutableStateOf<Pair<String, Int>?>(null) }  // "+10 s", side
    LaunchedEffect(bubble) { if (bubble != null) { delay(700); bubble = null } }

    /** A tap that isn't the start of a double tap. Only while browsing does it do anything. */
    fun singleTap(at: Offset) {
        val sc = scene ?: return
        val s = sc.sheet
        if (sc.script.times == null || sc.script.loop || player.track?.key != sc.key) return
        val browsing = abs(browse) > 0.05f || browseReturn?.isActive == true
        if (!browsing) return  // otherwise a tap just wakes the dock
        val i = s.lineAt(shownPos(s), at.y)
        if (i < 0 || s.isCard(i)) return
        val now = SystemClock.uptimeMillis()
        if (i == armed && now - armedAt[0] > 250) { playFrom(sc, i); return }
        // First tap: bring the line to the middle; a second tap plays from it.
        armed = i
        armedAt[0] = now
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        browseReturn?.cancel()
        browseReturn = scope.launch {
            animate(browse, i - pos.value, animationSpec = tween(320, easing = TRANSITION_EASING)) { v, _ -> browse = v }
            delay(ARMED_MS)
            armed = -1
            animate(browse, 0f, animationSpec = tween(800, easing = TRANSITION_EASING)) { v, _ -> browse = v }
        }
    }

    val touch = object : GlassTouch {
        override fun holdable(at: Offset): Int {
            if (bare || showControls || showTuning || held != null) return -1
            val sc = scene ?: return -1
            if (sc.script.loop || player.track == null || sc.key != player.track?.key) return -1
            val i = sc.sheet.lineAt(shownPos(sc.sheet), at.y)
            if (i < 0 || sc.sheet.isCard(i)) return -1
            val text = sc.script.lines.getOrNull(i)?.toString() ?: return -1
            return if (text == GAP_DOTS || text.isBlank()) -1 else i
        }

        override fun ring(at: Offset?) {
            ringAt = at
            scope.launch {
                ringProgress.snapTo(0f)
                if (at != null) ringProgress.animateTo(1f, tween(HOLD_MS.toInt(), easing = LinearEasing))
            }
        }

        override fun hold(line: Int, at: Offset) {
            val sc = scene ?: return
            val text = sc.script.lines.getOrNull(line)?.toString() ?: return
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            browseReturn?.cancel()  // the lines stay put while the menu is open
            held = Held(sc, line, text, at.y)
        }

        override fun tap(at: Offset) {
            if (bare) return
            if (held != null) { closeMenu(); return }
            if (showControls) { showControls = false; return }
            if (showTuning) { showTuning = false; return }
            val now = SystemClock.uptimeMillis()
            if (now < guardUntil[0]) return
            // Double-tap a side to skip 10 s (if turned on). Taps there wait a moment to see if a second comes.
            if (settings.doubleTapSeek && player.track != null && screen.width > 0) {
                val side = when {
                    at.x < screen.width * 0.3f -> -1
                    at.x > screen.width * 0.7f -> 1
                    else -> 0
                }
                if (side != 0) {
                    val p = pendingTap[0]
                    if (p != null && p.side == side && now - p.at < DOUBLE_TAP_MS) {
                        p.job.cancel()
                        pendingTap[0] = null
                        val dur = player.track?.durationMs ?: 0L
                        val to = (player.positionMs() + side * 10_000L).coerceIn(0L, (dur - 1000).coerceAtLeast(0L))
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        seekWithUndo(to, if (side < 0) "Back 10 s" else "Ahead 10 s")
                        bubble = (if (side < 0) "−10 s" else "+10 s") to side
                        return
                    }
                    p?.job?.cancel()
                    pendingTap[0] = PendingTap(side, now, scope.launch {
                        delay(DOUBLE_TAP_MS)
                        pendingTap[0] = null
                        singleTap(at)
                    })
                    return
                }
            }
            singleTap(at)
        }

        override fun dragStart(at: Offset, delta: Offset): Boolean {
            val sc = scene
            val canBrowse = sc != null && sc.script.times != null && !sc.script.loop && sc.sheet.size > 1 && held == null
            val browsing = canBrowse && abs(delta.y) > abs(delta.x)
            if (browsing) { browseReturn?.cancel(); armed = -1 }
            else wipe?.add(at.x, at.y, SystemClock.uptimeMillis(), true)
            return browsing
        }

        override fun drag(at: Offset, from: Offset, delta: Offset, browsing: Boolean) {
            val now = SystemClock.uptimeMillis()
            lastTouch[0] = now
            if (!browsing) { wipe?.add(at.x, at.y, now, false); return }
            val s = scene?.sheet ?: return
            val step = screen.width * 0.2f  // finger travel per line
            val shown = (pos.value + browse - delta.y / step).coerceIn(0f, (s.size - 1).toFloat())
            browse = shown - pos.value
        }

        override fun dragEnd(browsing: Boolean) { if (browsing) returnFromBrowse() }

        override fun pinch(zoom: Float) {
            if (bare || scene == null) return
            pinch = zoom.coerceIn(0.8f / settings.textScale, 1.25f / settings.textScale)
        }

        override fun pinchEnd(zoom: Float) {
            if (bare) return
            val target = ((settings.textScale * pinch * 20f).roundToInt() / 20f).coerceIn(0.8f, 1.25f)
            if (abs(target - settings.textScale) < 0.001f) {
                scope.launch { animate(pinch, 1f, animationSpec = tween(250)) { v, _ -> pinch = v } }
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                settings.textScale = target  // laid out again; the preview holds until the new size is ready
            }
        }
    }
    val touchState = rememberUpdatedState<GlassTouch>(touch)
    val edgePx = with(density) { 14.dp.toPx() }

    // The lyric line on the glass right now, as text (not the title card, gap dots or the demo).
    val currentLine: String? = scene?.let { sc ->
        sc.script.lines.getOrNull(focusLine)
            ?.takeIf { !sc.script.loop && sc.key == track?.key && !isTitleCard(it) && it.toString() != GAP_DOTS }
            ?.toString()
    }

    // The home-screen widget follows along (only does anything if there is one).
    // The song and play state right away; the line only when leaving the app
    // (it can't be seen while the app is open, and each update resends the cover).
    val widgetLine by rememberUpdatedState(currentLine)
    val widgetTrack by rememberUpdatedState(track)
    val widgetPlaying by rememberUpdatedState(player.isPlaying)
    LaunchedEffect(track?.key, track?.art, player.isPlaying) {
        WidgetSync.update(context, track, player.isPlaying, widgetLine, fromApp = true)
    }
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose { WidgetSync.update(context, widgetTrack, widgetPlaying, widgetLine, fromApp = true) }
    }

    // An app shortcut asked for a page.
    val opening = host?.opening?.value
    LaunchedEffect(opening, player.track?.key) {
        when (opening) {
            null -> return@LaunchedEffect
            "journal" -> showJournal = true
            "settings" -> showTuning = true
            "lyrics" -> {
                // Only once this song's lyrics are on the glass (a cold start takes a moment).
                if (scene?.let { it.key == player.track?.key && !it.script.loop && it.script.lines.size > 1 } != true) {
                    delay(1500)
                }
                showAllLyrics = true
            }
        }
        host.opening.value = null
    }

    // Picture-in-picture when you leave, if wanted and something is playing.
    LaunchedEffect(settings.pipOnLeave, player.isPlaying) {
        host?.pipWanted = settings.pipOnLeave && player.isPlaying && !dream
    }
    // Shrinking or growing back: close any open panels.
    LaunchedEffect(pip) {
        if (pip) { showControls = false; showTuning = false; showQueue = false; held = null }
    }

    // Back closes whatever is open (activity only: the screen saver has no back).
    if (!bare) {
        androidx.activity.compose.BackHandler(
            syncing || showJournal || showPicker || showAllLyrics || showQueue || held != null || showControls || showTuning
        ) {
            when {
                syncing -> syncJob = null
                showQueue -> showQueue = false
                showPicker -> showPicker = false
                showAllLyrics -> showAllLyrics = false
                showJournal -> showJournal = false
                held != null -> closeMenu()
                showControls -> showControls = false
                else -> showTuning = false
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Notice every touch (without taking it): wakes the dock, unfreezes the glass.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.type == PointerEventType.Press) markTouch()
                        lastTouch[1] = SystemClock.uptimeMillis()  // a finger is on the glass: draw at the motion rate
                    }
                }
            }
            .pointerInput(Unit) { glassGestures(touchState, edgePx, HOLD_MS) }
            // Screen readers: the glass reads as the line being sung, and offers what the gestures do.
            .semantics {
                contentDescription = currentLine
                    ?: scene?.script?.status?.let { st -> listOfNotNull(track?.title, st).joinToString(". ") }
                    ?: track?.let { "${it.title}, ${it.artist}" } ?: "Halation"
                if (!bare) customActions = listOf(
                    CustomAccessibilityAction("Show controls") { showControls = true; true },
                    CustomAccessibilityAction(if (player.isPlaying) "Pause" else "Play") { player.playPause(); true },
                    CustomAccessibilityAction("Next song") { skip(true); true },
                    CustomAccessibilityAction("Previous song") { skip(false); true },
                    CustomAccessibilityAction("All lyrics") { showAllLyrics = true; true },
                    CustomAccessibilityAction("Queue") { showQueue = true; true },
                    CustomAccessibilityAction("Settings") { showTuning = true; true },
                )
            }
    ) {
        val lookLayer = remember { FloatArray(4) }
        val lookDraw = remember { FloatArray(4) }
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { screen = it }
                // The glass. Runs every frame; everything drawn below (in drawBehind)
                // is what it looks through.
                .graphicsLayer {
                    val sc = scene
                    val noise = noiseTile
                    val patches = frostMap
                    val w = wipe
                    val bd = shownBackdrop
                    if (sc == null || noise == null || patches == null || w == null || bd == null) {
                        renderEffect = null; return@graphicsLayer
                    }
                    val shader = shaderFor(level)
                    motionTick  // read so the layer updates with the springs
                    val s = sc.sheet
                    val p = shownPos(s)
                    val ms = player.positionMs() - currentOffset
                    val old = oldScene
                    lookNow(size.height, lookLayer)
                    val g = gradeNow()

                    // One line on the glass, in one of the shader's two slots.
                    fun slot(n: Int, sh: LyricSheet, scr: Script, i: Int, at: Float, mul: Float, dy: Float, zoom: Float, live: Boolean) {
                        val u = SLOT_UNIFORMS[n]
                        val ready = if (i >= 0) sh.frontOrNull(i) else null
                        val line = ready ?: FrontLine.EMPTY
                        val d = if (i >= 0) sh.distance(at, i) else 9f
                        val f = if (ready != null) sh.frontness(d) else 0f
                        val k = sh.scale(d) * zoom
                        val fy = sh.focusY(at)
                        val cy = if (i >= 0) fy + (sh.centerY(i) - fy) * zoom + dy else 0f
                        val card = i >= 0 && sh.isCard(i)  // the title card lies flat
                        val fresh = slotOwner[n] !== sh || slotLine[n] != i
                        // Word highlight: how far the singing has got in this line.
                        val words = if (i >= 0 && live && !card) scr.words?.getOrNull(i) else null
                        val (sweepRow, sweepX) = if (words != null && ready != null && player.track != null) {
                            line.sweepAt(sungChars(words, scr.ends?.getOrNull(i), scr.lines.getOrNull(i)?.length ?: 0, ms))
                        } else 99f to 0f
                        // The word that just started swells for a moment: quick rise, soft fall.
                        var pulse = 0f
                        val wi = if (words != null && ready != null && player.isPlaying) currentWord(words, ms) else -1
                        if (wi >= 0) {
                            val since = (ms - words!![wi].ms).toFloat()
                            if (since < 700f) {
                                if (fresh || slotWord[n] != wi) {
                                    line.wordBox(words[wi].start, words[wi].end, wordBoxes[n])
                                    slotWord[n] = wi
                                }
                                pulse = exp(-since / 170f) * smoothstep(0f, 45f, since) *
                                    0.14f * (settings.bulge / 0.3f).coerceIn(0f, 1.5f) * f
                            }
                        }
                        // Left-aligned: the text's middle is left of the screen's, and it keeps its left edge as it scales.
                        val mid = sh.centerX
                        val lx = if (i >= 0 && sh.alignedLeft(i)) sh.left + line.textWidth / 2f * k else mid
                        // Readability: measure the background behind this line.
                        if (ready != null) {
                            bd.measure(lx, cy, line.textWidth / 2f * k, line.textHeight / 2f * k, measured)
                            val inkTarget = smoothstep(0.56f, 0.70f, measured[0])
                            val plateTarget = smoothstep(0.07f, 0.18f, measured[1])
                            if (fresh) {  // a different line: start from its own values
                                slotOwner[n] = sh; slotLine[n] = i; slotWord[n] = -1
                                slotInk[n] = inkTarget; slotPlate[n] = plateTarget; slotLum[n] = measured[0]
                            } else {
                                slotInk[n] += (inkTarget - slotInk[n]) * 0.08f
                                slotPlate[n] += (plateTarget - slotPlate[n]) * 0.08f
                                slotLum[n] += (measured[0] - slotLum[n]) * 0.08f
                            }
                        }
                        shader.setInputShader(u.text, line.textShader)
                        shader.setInputShader(u.glow, line.glowShader)
                        shader.setInputShader(u.shadow, line.shadowShader)
                        val ox = if (lx == mid) mid - line.bitmap.width / 2f else lx - (line.pad + line.textWidth / 2f)
                        shader.setFloatUniform(u.origin, ox, cy - line.bitmap.height / 2f)
                        shader.setFloatUniform(u.size, line.bitmap.width.toFloat(), line.bitmap.height.toFloat())
                        shader.setFloatUniform(u.center, lx, cy)
                        // The dome is a bit bigger than the text so the edges curve away gently.
                        shader.setFloatUniform(u.radius, line.textWidth / 2f * 1.2f * k, line.textHeight / 2f * 1.5f * k)
                        shader.setFloatUniform(u.scale, k)
                        shader.setFloatUniform(u.bulge, if (card) 0f else settings.bulge * easeOutBack(f) * mul)
                        shader.setFloatUniform(u.alpha, f * mul)
                        shader.setFloatUniform(u.rows, line.rowEdges)
                        shader.setFloatUniform(u.sweepRow, sweepRow)
                        shader.setFloatUniform(u.sweepX, sweepX)
                        shader.setFloatUniform(u.ink, slotInk[n])
                        shader.setFloatUniform(u.lum, slotLum[n])
                        shader.setFloatUniform(u.plate, slotPlate[n])
                        shader.setFloatUniform(u.wordBox, wordBoxes[n])
                        shader.setFloatUniform(u.wordPulse, pulse * mul)
                    }

                    if (old != null) {
                        // A change: the old scene's line leaves in one slot while the new one's arrives in the other.
                        val oi = old.sheet.frontIndex(oldPos[0])
                        slot(0, old.sheet, old.script, if (continuity) -1 else oi, oldPos[0], lookLayer[0], lookLayer[1], oldBase[2], live = false)
                        val newMul = if (continuity) (1f - dip.value) * (1f - 0.55f * leaving.value) else lookLayer[2]
                        slot(1, s, sc.script, s.frontIndex(p), p, newMul, lookLayer[3], pinch, live = true)
                    } else {
                        // Up to two lines on the glass: the one leaving and the one arriving.
                        s.glassLines(p, pair)
                        slot(0, s, sc.script, pair[0], p, lookLayer[2], lookLayer[3], pinch, live = true)
                        slot(1, s, sc.script, pair[1], p, lookLayer[2], lookLayer[3], pinch, live = true)
                    }

                    val t = tintMultiplier(g.tint)
                    for (k in 0..2) t[k] *= dayTone[k]
                    val boost = surge.value
                    // Mid-change, the glass breathes: the frost thickens for a moment and hides the swap.
                    val breath = if (old != null && songChange) sceneMix.value.let { 4f * it * (1f - it) } else 0f
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("weather", weatherNow.weather.id)
                    val music = pulse.level * 0.22f + pulse.hit * 0.12f
                    shader.setFloatUniform("rainAmount", (rainAmount.value + boost * 0.25f + music).coerceAtMost(1f))
                    shader.setFloatUniform("frost", (frostAmount.value + boost * 0.06f + breath * 0.22f).coerceAtMost(1f))
                    shader.setFloatUniform("defocus", breath)
                    shader.setFloatUniform("flash", flash.value)
                    shader.setFloatUniform("grain", settings.grain)
                    shader.setFloatUniform("tilt", tilt.x * tiltK, tilt.y * tiltK)
                    shader.setFloatUniform("lean", tilt.lean * tiltK)
                    shader.setFloatUniform("halation", settings.halation)
                    val box = bd.poster
                    if (box != null) shader.setFloatUniform("clearBox", box.left, box.top, box.right, box.bottom)
                    else shader.setFloatUniform("clearBox", 0f, 0f, size.width, size.height)
                    shader.setFloatUniform("clearAmount", clear.value * (if (box != null) 1f else 0.45f))
                    shader.setInputShader("noiseTile", noise)
                    shader.setInputShader("frostMap", patches)
                    shader.setInputShader("wipeMap", w.shader)
                    shader.setInputShader("hazeMap", bd.haze)
                    shader.setFloatUniform("focusY", s.focusY(p) + lookLayer[3])
                    shader.setFloatUniform("haloColor", g.halo.red, g.halo.green, g.halo.blue)
                    shader.setFloatUniform("tintColor", t[0], t[1], t[2])
                    shader.setFloatUniform("iceColor", g.ice.red, g.ice.green, g.ice.blue)
                    shader.setFloatUniform("textColor", g.text.red, g.text.green, g.text.blue)
                    shader.setFloatUniform("inkColor", g.ink.red, g.ink.green, g.ink.blue)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "sharp").asComposeRenderEffect()
                }
                // Behind the glass: the background (drifting slowly) and the lines that aren't current.
                .drawBehind {
                    val t = time  // redraw with the glass (the colour field drifts)
                    motionTick    // and while lines move
                    lookNow(size.height, lookDraw)
                    val bd = shownBackdrop
                    // Lines behind the glass: white, or the cover's deep ink where the background is bright.
                    val deep = gradeNow().ink
                    val inkAt: (Float) -> Int = { y ->
                        lerp(Color.White, deep, smoothstep(0.56f, 0.70f, bd?.brightnessAt(y) ?: 0f)).toArgb()
                    }
                    drawIntoCanvas { c ->
                        val nc = c.nativeCanvas
                        val e = maxOf(lineEnergy(), pulse.hit * 0.8f)
                        previousBackdrop?.draw(nc, size.width, size.height, t, 1f, e, tilt.x * tiltK, tilt.y * tiltK)
                        bd?.draw(nc, size.width, size.height, t, backdropFade.value, e, tilt.x * tiltK, tilt.y * tiltK)
                        oldScene?.let { o -> o.sheet.drawBehind(nc, oldPos[0], inkAt, lookDraw[0], lookDraw[1], oldBase[2]) }
                        scene?.let { sc -> sc.sheet.drawBehind(nc, shownPos(sc.sheet), inkAt, lookDraw[2], lookDraw[3], pinch) }
                    }
                }
        )

        val overlay = syncing || showJournal || showAllLyrics || showPicker || showQueue
        val dockVisible = track != null && !showControls && !showTuning && !overlay && !bare && held == null

        // The ring that fills while a line is held.
        ringAt?.let { at ->
            HoldRing(
                { ringProgress.value },
                Modifier.offset { IntOffset((at.x - 32.dp.toPx()).roundToInt(), (at.y - 32.dp.toPx()).roundToInt()) },
            )
        }

        // Why there are no lyrics (with something to do about it): under the
        // title card when that's all there is, else out of the way at the bottom.
        val sc = scene
        val status = sc?.script?.status
        val card = sc?.sheet?.takeIf { it.cardOnly }  // only the title card: the pill sits under it
        AnimatedVisibility(
            status != null && player.hasAccess && !showControls && !overlay && held == null && !pip,
            enter = fadeIn(tween(500)), exit = fadeOut(tween(250)),
            modifier = if (card != null) {
                Modifier.align(Alignment.TopCenter).offset {
                    motionTick
                    IntOffset((card.centerX - screen.width / 2f).roundToInt(), (card.bottomOf(0) + 18.dp.toPx()).roundToInt())
                }
            } else {
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = if (dockVisible) 84.dp else 28.dp)
            },
        ) {
            StatusPill(
                status.orEmpty(), sc?.script?.action?.takeIf { !bare }?.label, uiFont,
            ) { sc?.script?.action?.let(::statusAction) }
        }

        // While browsing, after tapping a line once.
        AnimatedVisibility(
            armed >= 0 && !showControls && !overlay, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(bottom = if (dockVisible) 84.dp else 28.dp),
        ) {
            NotePill("Tap it again to play from there", uiFont)
        }

        // The last seconds of a song: what's next (above the dock, clear of the status pill).
        AnimatedVisibility(
            upNext && status == null && armed < 0 && !showControls && !overlay && held == null && !bare,
            enter = fadeIn(tween(700)) + slideInVertically(tween(700)) { it / 3 },
            exit = fadeOut(tween(400)),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(bottom = if (dockVisible) 84.dp else 28.dp),
        ) {
            UpNextCard(player.nextTitle.orEmpty(), player.nextArtist, uiFont)
        }

        // Double-tap skip: which way, and how far.
        bubble?.let { (text, side) ->
            SeekBubble(
                text,
                Modifier.align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 28.dp),
            )
        }

        // First run (once access is granted): a short tour of the gestures.
        AnimatedVisibility(
            !settings.hintShown && player.hasAccess && !showControls && !showTuning && !overlay && !bare,
            enter = fadeIn(tween(800)), exit = fadeOut(tween(400)),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 24.dp, start = 16.dp, end = 16.dp),
        ) {
            Tour(uiFont) { settings.hintShown = true }
        }

        // The dock: always there while a song plays, fading back when untouched.
        AnimatedVisibility(
            dockVisible, enter = fadeIn(tween(250)), exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (track != null) Dock(
                player, track, uiFont, clock = { time }, faded = !dockAwake,
                onExpand = { showControls = true },
                onSettings = { showTuning = true },
                onQueue = { showQueue = true },
                onSkip = ::skip,
                onInteract = ::markTouch,
            )
        }

        // The full controls.
        AnimatedVisibility(
            showControls && track != null && !overlay && !bare,
            enter = fadeIn(tween(180)) + slideInVertically(tween(260)) { it / 8 },
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (track != null) ControlsPanel(
                player, track, uiFont, clock = { time }, sleep = sleep,
                lineAt = ::lyricAt,
                starred = currentLine != null && journal.isStarred(track.key, currentLine),
                onStar = currentLine?.let { line -> { toggleStar(track, line) } },
                onShare = currentLine?.let { line -> { shareText(line) } },
                syncLabel = if ((lyrics as? LyricsResult.Synced) != null) "Re-time lyrics" else "Sync lyrics",
                onSync = syncLines?.let { { showControls = false; openSync() } },
                offsetMs = if (lyrics is LyricsResult.Synced) songOffset else null,
                onNudge = { d -> settings.setOffsetFor(track.key, (songOffset + d).coerceIn(-3000, 3000)) },
                onJournal = { showControls = false; showJournal = true },
                onSettings = { showControls = false; showTuning = true },
                onAllLyrics = scene?.takeIf { it.key == track.key && !it.script.loop && it.script.lines.size > 1 }
                    ?.let { { showControls = false; showAllLyrics = true } },
                onWrongLyrics = { showControls = false; showPicker = true },
                onQueue = { showControls = false; showQueue = true },
                onSeek = { seekWithUndo(it, "Moved to ${clockText(it)}") },
                onSkip = ::skip,
            ) { controlsTouched++ }
        }

        // Holding a line: star, share, copy, play from here.
        AnimatedVisibility(held != null && !overlay, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            val h = remember { mutableStateOf<Held?>(null) }
            held?.let { h.value = it }  // keep showing it while it fades out
            val m = h.value ?: return@AnimatedVisibility
            Box(Modifier.fillMaxSize()) {
                val t = track
                val dpY = with(density) { m.y.toDp() }
                val dpH = with(density) { screen.height.toDp() }
                val place = if (m.y < screen.height * 0.55f) {
                    Modifier.align(Alignment.TopCenter).padding(top = dpY + 44.dp)
                } else {
                    Modifier.align(Alignment.BottomCenter).padding(bottom = (dpH - dpY + 44.dp).coerceAtLeast(0.dp))
                }
                val times = m.scene.script.times
                LineMenu(
                    m.text,
                    starred = t != null && journal.isStarred(t.key, m.text),
                    font = uiFont,
                    onStar = { t?.let { toggleStar(it, m.text) }; closeMenu() },
                    onShare = { shareText(m.text); closeMenu() },
                    onCopy = { copy(m.text); closeMenu() },
                    onPlayFrom = if (times != null && m.scene === scene && m.line != targetLine) {
                        { held = null; playFrom(m.scene, m.line) }
                    } else null,
                    modifier = place.padding(horizontal = 16.dp),
                )
            }
        }

        // Tap-to-sync editor.
        syncJob?.let { job ->
            SyncEditor(
                player, job.track, job.lines, mine = job.mine, canPublish = job.publishable,
                userDir = context.filesDir, font = uiFont,
                onRemoved = { saved ->
                    undo = Undo("Your timing removed") {
                        UserLyrics.save(context.filesDir, job.track, saved)
                        lyricsCache.clear(); lyricsVersion++
                    }
                },
            ) { changed ->
                syncJob = null
                if (changed) { lyricsCache.clear(); lyricsVersion++ }
            }
        }

        // The whole song on one page, and picking another version.
        val pageScene = scene?.takeIf { it.key == track?.key }
        if (showAllLyrics && track != null && pageScene != null) LyricsPage(
            track, pageScene.script.lines, current = { focusLine }, font = uiFont,
            onPlayFrom = pageScene.script.times?.let { { i: Int -> showAllLyrics = false; playFrom(pageScene, i) } },
            onWrong = { showAllLyrics = false; showPicker = true },
        ) { showAllLyrics = false }
        // The queue: a sheet from the bottom.
        AnimatedVisibility(
            showQueue && !bare,
            enter = fadeIn(tween(160)) + slideInVertically(tween(280)) { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 3 },
        ) {
            QueueSheet(player, uiFont, onPlay = ::playFromQueue) { showQueue = false }
        }
        if (showPicker && track != null) {
            val picked = remember(track.key, lyricsVersion) { LrcLib.hasChoice(track, context.filesDir) }
            LyricsPicker(track, uiFont, picked, onPick = ::pickLyrics, onAutomatic = ::automaticLyrics) { showPicker = false }
        }

        // The journal.
        if (showJournal) JournalScreen(
            journal, uiFont, onShare = ::shareStar,
            onRemove = { s -> journal.remove(s); undo = Undo("Star removed") { journal.restore(s) } },
        ) { showJournal = false }

        // First run: ask for access.
        AnimatedVisibility(
            !player.hasAccess && !bare, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            AccessCard(player, uiFont)
        }

        // Settings (the dock's sliders button).
        AnimatedVisibility(
            showTuning && !overlay && !bare,
            enter = fadeIn(tween(200)) + slideInVertically(tween(280)) { it / 3 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 4 },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                SettingsSheet(
                    settings, songKey = track?.key, grade = shownBackdrop?.grade ?: fallbackGrade,
                    testCover = testCover, onTestCover = { testCover = it },
                    onJournal = { showTuning = false; showJournal = true },
                    onClose = { showTuning = false },
                    skyLabel = sky?.label,
                )
                if (settings.showReadout) DebugOverlay(
                    lines = {
                        listOf(
                            "$fps fps (aim $restFps, $motionFps moving) · ${screen.width}×${screen.height}" +
                                if (saving) " · battery saver" else "",
                            "quality ${listOf("full", "lighter", "lightest")[level]}" +
                                if (settings.quality == Quality.Auto) " (auto)" else " (fixed)",
                            "headroom " + thermal.headroom.let { if (it.isFinite()) "%.2f".format(it) else "n/a" } +
                                " · battery " + thermal.batteryTemp.let { if (it.isFinite()) "%.1f°C".format(it) else "n/a" },
                            "cover $artInfo",
                            run {
                                val rt = Runtime.getRuntime()
                                val heap = (rt.totalMemory() - rt.freeMemory()) shr 20
                                val native = android.os.Debug.getNativeHeapAllocatedSize() shr 20
                                val mins = (SystemClock.elapsedRealtime() - openedAt) / 60_000
                                "memory ${heap} MB + ${native} MB · late frames $hitches/s · open ${mins / 60}h ${mins % 60}m"
                            },
                            "app ${player.source ?: "-"} · queue ${player.queueSize}",
                            "buttons: " + player.customActions.joinToString { it.name.toString() }.ifEmpty { "none" },
                        )
                    },
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
                )
            }
        }

        // Undo, above everything (top centre: never under a finger reaching for the controls).
        val lastUndo = remember { mutableStateOf<Undo?>(null) }
        undo?.let { lastUndo.value = it }
        AnimatedVisibility(
            undo != null && !bare, enter = fadeIn(tween(200)), exit = fadeOut(tween(300)),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp),
        ) {
            lastUndo.value?.let { u ->
                UndoPill(u, uiFont) {
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    undo = null
                    u.action()
                }
            }
        }
    }
}

/** Index of the word being sung at `ms` (the last one started), or -1 before the first. */
private fun currentWord(words: List<Word>, ms: Long): Int {
    var lo = 0
    var hi = words.size - 1
    var found = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (words[mid].ms <= ms) { found = mid; lo = mid + 1 } else hi = mid - 1
    }
    return found
}

/** Plain (untimed) lyrics: spread the lines evenly over the song. Rough, but it moves. */
private fun evenly(n: Int, durationMs: Long): List<Long>? =
    if (durationMs <= 0 || n == 0) null else List(n) { it * durationMs / n }
