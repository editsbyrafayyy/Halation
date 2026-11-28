package dev.halation

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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

/**
 * What the lyric sheet shows.
 * @property times  when each line starts, in ms (null = not timed: stays on line 0, or loops)
 * @property words  per line, when each word is sung (exact or estimated); null = no highlight
 * @property ends   per line, when it finishes, if known
 * @property status a small note at the bottom ("No lyrics found"), or null
 */
private class Script(
    val lines: List<CharSequence>,
    val times: List<Long>?,
    val loop: Boolean,
    val status: String?,
    val words: List<List<Word>>? = null,
    val ends: List<Long?>? = null,
)

/** What the sync editor was opened for. */
private class SyncJob(val track: Track, val lines: List<String>, val mine: Boolean, val publishable: Boolean)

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

/** Paused and untouched this long: the glass stops redrawing entirely until touched or played. */
private const val FREEZE_AFTER_MS = 60_000L

@Composable
fun HalationScreen(agsl: String, fallbackCover: Bitmap, typeface: Typeface, dream: Boolean = false) {
    val context = LocalContext.current
    val view = LocalView.current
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
    val uiFont = remember { FontFamily(typeface) }
    val pair = remember { IntArray(2) }

    // Keep the screen awake while music plays (if wanted).
    LaunchedEffect(player.isPlaying, settings.keepAwake) {
        view.keepScreenOn = settings.keepAwake && player.isPlaying
    }

    // ---- Quality and frame rate ----
    // The glass is a full-screen shader: the app's main battery and heat cost.
    // Level 0 = full detail, 1 = lighter, 2 = lightest (automatic: by temperature).
    val level = when (settings.quality) {
        Quality.Auto -> thermal.level
        Quality.High -> 0
        Quality.Balanced -> 1
        Quality.Low -> 2
    }
    val shaders = remember { arrayOfNulls<RuntimeShader>(3) }
    fun shaderFor(l: Int) = shaders[l] ?: RuntimeShader(
        agsl.replace("HAZE_TAPS", HAZE_TAPS[l]).replace("HAZE_MAP", HAZE_MAP[l])
    ).also { shaders[l] = it }
    // Redraws per second: 60 (120 in Smooth), 30 while paused; lower when warm.
    // Moving lyrics still animate at the display's full rate.
    val targetFps = run {
        val base = when {
            !player.isPlaying -> 30
            settings.smooth && !dream -> 120
            else -> 60
        }
        when (level) { 0 -> base; 1 -> minOf(base, 45); else -> minOf(base, 30) }
    }
    LaunchedEffect(settings.smooth) { (context as? Activity)?.preferRefreshRate(if (settings.smooth) 120f else null) }

    // Touches: wake the dock, and keep the glass from freezing.
    val lastTouch = remember { longArrayOf(SystemClock.uptimeMillis()) }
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

    val track = player.track
    LaunchedEffect(track?.key, player.isPlaying) {
        val t = track ?: return@LaunchedEffect
        if (!player.isPlaying) return@LaunchedEffect
        delay(30_000)
        journal.recordPlay(t)
    }
    val songOffset = settings.offsetFor(track?.key)
    val currentOffset by rememberUpdatedState(songOffset)

    // ---- Lyrics for the current song (cached per song; network failures retry next time) ----
    val lyricsCache = remember { mutableMapOf<String, LyricsResult>() }
    val romanize = settings.romanize
    var lyricsVersion by remember { mutableIntStateOf(0) }  // bumps after the sync editor saves
    val lyrics by produceState<LyricsResult?>(null, track?.key, romanize, lyricsVersion) {
        value = null
        val t = track ?: return@produceState
        val cacheKey = t.key + if (romanize) "|r" else ""
        value = lyricsCache[cacheKey]
            ?: LrcLib.find(t, romanize, context.cacheDir, context.filesDir)
                .also { if (it != LyricsResult.Failed) lyricsCache[cacheKey] = it }
    }

    val script = remember(player.hasAccess, track?.key, lyrics) {
        // The title card: shown while lyrics load, when there are none, and as the intro.
        val heading = listOfNotNull(track?.let { titleCard(it.title, it.artist, it.album) })
        when {
            track == null -> Script(
                PLACEHOLDER_LYRICS, null, loop = true,
                status = if (player.hasAccess) "Play something on Spotify" else null,
            )
            else -> when (val r = lyrics) {
                null -> Script(heading, null, false, "Finding lyrics…")
                is LyricsResult.Synced -> {
                    val t = buildTimeline(track.title, r.lyrics)
                    val lines: List<CharSequence> =
                        if (t.hasIntro) listOf(heading.first()) + t.lines.drop(1) else t.lines
                    Script(lines, t.times, false, r.note, t.words, t.ends)
                }
                is LyricsResult.Plain -> Script(
                    r.lines, evenly(r.lines.size, track.durationMs), false,
                    r.note ?: "Not synced yet: tap, then Sync lyrics to time them",
                )
                LyricsResult.Instrumental -> Script(heading, null, false, "Instrumental")
                LyricsResult.NotLatin -> Script(heading, null, false, "No English lyrics for this song")
                LyricsResult.NotFound -> Script(heading, null, false, "No lyrics found")
                LyricsResult.Failed -> Script(heading, null, false, "Couldn't reach the lyrics service")
            }
        }
    }
    val currentScript by rememberUpdatedState(script)

    // ---- Layout and textures: per screen size (and script/weight/size), off the main thread ----
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val sheet by produceState<LyricSheet?>(null, screen, script, settings.weight, settings.textScale) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            LyricSheet(script.lines, screen.width, screen.height, typeface, settings.weight, script.loop, settings.textScale)
        }
    }
    val noiseTile by produceState<BitmapShader?>(null) {
        value = withContext(Dispatchers.Default) { FrostTextures.noiseTile() }
    }
    val frostMap by produceState<BitmapShader?>(null, screen) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            FrostTextures.patches(screen.width, screen.height)
        }
    }
    val brushPx = with(LocalDensity.current) { 56.dp.toPx() }
    val wipe = remember(screen) {
        if (screen.width > 0) GlassWipe(screen.width, screen.height, brushPx) else null
    }

    // ---- Which line should be current ----
    var targetLine by remember { mutableIntStateOf(0) }
    LaunchedEffect(script) {
        targetLine = 0
        if (!script.loop) return@LaunchedEffect
        while (true) { delay(3800); targetLine++ }  // idle demo: advance on a timer
    }

    // Move to it: glide for nearby lines, jump for a new song or a big seek.
    val pos = remember { Animatable(0f) }
    val shownSheet = remember { arrayOfNulls<LyricSheet>(1) }
    LaunchedEffect(targetLine, sheet) {
        val s = sheet ?: return@LaunchedEffect
        val target = targetLine.toFloat()
        if (s !== shownSheet[0] || abs(target - pos.value) > 3f) {
            shownSheet[0] = s
            pos.snapTo(target)
        } else {
            pos.animateTo(target, tween(TRANSITION_MS, easing = TRANSITION_EASING))
        }
    }

    // Browsing: a vertical swipe scrolls the lyrics by hand (in lines);
    // a few seconds after letting go they drift back to the current line.
    var browse by remember { mutableFloatStateOf(0f) }
    var browseReturn by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(script) { browseReturn?.cancel(); browse = 0f }
    fun shownPos(s: LyricSheet): Float {
        val p = pos.value + browse
        return if (s.loop) p else p.coerceIn(0f, (s.size - 1).toFloat())
    }
    val focusLine by remember { derivedStateOf { sheet?.let { it.frontIndex(shownPos(it)) } ?: 0 } }

    // Render the images of the lines around the one in focus.
    LaunchedEffect(sheet, focusLine) {
        val s = sheet ?: return@LaunchedEffect
        val t = focusLine
        withContext(Dispatchers.Default) {
            // Nearest first: the focused line and the next matter most.
            for (k in listOf(t, t + 1, t - 1, t + 2, t - 2, t + 3, t - 3, t + 4, t - 4)) {
                s.prepare(k, front = k in t - 1..t + 1)
            }
        }
        s.keepOnly(t - 1..t + 1, t - 5..t + 5)
    }

    // ---- Covers ----
    // A full-size copy when we can find one (the music app's is often small).
    val hiRes by produceState<Cover?>(null, track?.key, track?.art != null, settings.sharperCovers) {
        value = null
        val t = track ?: return@produceState
        if (settings.sharperCovers) value = ArtFetcher.find(t, t.art, context.cacheDir)
    }
    var testCover by remember { mutableIntStateOf(-1) }
    val testArt = remember(testCover) { if (testCover >= 0) TestCovers.make(testCover) else null }
    val art = when {
        track != null -> hiRes?.bitmap ?: track.art ?: fallbackCover
        testArt != null -> testArt
        else -> fallbackCover
    }
    val artSource = when {
        track != null && hiRes != null -> hiRes!!.source
        track?.art != null -> player.source ?: "app"
        testArt != null -> "test"
        else -> "fallback"
    }

    // The background, made per cover/screen/style off the main thread; crossfades on change.
    // `artKey`: same picture? (A sharper copy of the same cover swaps in without a crossfade.)
    val artKey = track?.key ?: "demo$testCover"
    val backdrop by produceState<Backdrop?>(null, art, screen, settings.backdrop) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            Backdrop(art, screen.width, screen.height, settings.backdrop, artKey)
        }
    }
    var shownBackdrop by remember { mutableStateOf<Backdrop?>(null) }
    var previousBackdrop by remember { mutableStateOf<Backdrop?>(null) }
    val backdropFade = remember { Animatable(1f) }
    val fadeJob = remember { arrayOfNulls<Job>(1) }
    LaunchedEffect(backdrop) {
        val b = backdrop ?: return@LaunchedEffect
        val shown = shownBackdrop
        if (shown != null && shown.key == b.key && shown.style == b.style) {
            shownBackdrop = b  // same picture, just sharper: any running fade carries on
            return@LaunchedEffect
        }
        fadeJob[0]?.cancel()
        previousBackdrop = shown
        shownBackdrop = b
        fadeJob[0] = scope.launch {
            backdropFade.snapTo(if (shown == null) 1f else 0f)
            backdropFade.animateTo(1f, tween(1400))
            previousBackdrop = null
        }
    }

    val fallbackGrade = remember { Grade.of(fallbackCover) }
    val grade by produceState(fallbackGrade, art) { value = withContext(Dispatchers.Default) { Grade.of(art) } }
    val colorAnim = tween<Color>(1400)
    val halo by animateColorAsState(grade.halo, colorAnim, label = "halo")
    val tint by animateColorAsState(grade.tint, colorAnim, label = "tint")
    val ice by animateColorAsState(grade.ice, colorAnim, label = "ice")
    val textColor by animateColorAsState(grade.text, colorAnim, label = "text")
    val deepInk by animateColorAsState(grade.ink, colorAnim, label = "deepInk")

    // Readability, per line: how bright/busy the background is right behind it
    // decides light vs dark text and how much the glass fogs behind it.
    // Smoothed, so a line never flickers between the two.
    val measured = remember { FloatArray(2) }
    val slotInk = remember { FloatArray(2) }
    val slotPlate = remember { FloatArray(2) }
    val slotLum = remember { FloatArray(2) }
    val slotLine = remember { intArrayOf(-1, -1) }
    // The word being sung per slot, and its box (for the swell as it starts).
    val slotWord = remember { intArrayOf(-1, -1) }
    val slotWordLine = remember { intArrayOf(-1, -1) }
    val wordBoxes = remember { arrayOf(FloatArray(4), FloatArray(4)) }
    // Lines behind the glass: white, or the cover's deep ink where the background is bright.
    val inkAt: (Float) -> Int = { y ->
        val b = shownBackdrop?.brightnessAt(y) ?: 0f
        lerp(Color.White, deepInk, smoothstep(0.56f, 0.70f, b)).toArgb()
    }

    // ---- Weather events ----
    // A new song: the weather surges for a moment, then settles.
    val surge = remember { Animatable(0f) }
    LaunchedEffect(track?.key) {
        if (track == null) return@LaunchedEffect
        surge.snapTo(1f)
        surge.animateTo(0f, tween(3200, easing = LinearOutSlowInEasing))
    }
    // Lightning (Storm): a double flicker every so often.
    val flash = remember { Animatable(0f) }
    LaunchedEffect(settings.lightning, settings.weather) {
        flash.snapTo(0f)
        if (!settings.lightning || settings.weather != Weather.Rain) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(6000, 16000))
            flash.animateTo(1f, tween(40))
            flash.animateTo(0.2f, tween(90))
            flash.animateTo(0.75f, tween(50))
            flash.animateTo(0f, tween(1100, easing = LinearOutSlowInEasing))
        }
    }

    val tilt by rememberTilt()

    // ---- Frame loop: clock, FPS, springs, wipes, and following the song position ----
    var time by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(0) }
    var motionTick by remember { mutableIntStateOf(0) }
    val currentFps by rememberUpdatedState(targetFps)
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var last = start
        var lastDraw = start
        var windowStart = start
        var frames = 0
        var asked = Float.NaN
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(1f / 30f)
            last = now

            val times = currentScript.times
            if (times != null && player.track != null) {
                val r = times.binarySearch(player.positionMs() + LEAD_MS - currentOffset)
                val line = (if (r >= 0) r else -r - 2).coerceAtLeast(0)
                if (line != targetLine) targetLine = line
            }
            val moving = sheet?.let { it.step(shownPos(it), dt) } == true || pos.isRunning
            if (moving) motionTick++

            // Advancing the clock is what redraws the glass; skip frames to hit
            // the target rate (with some slack so 60 on a 60 Hz display isn't halved).
            // Paused and untouched for a minute: stop redrawing altogether.
            val frozen = !player.isPlaying && !moving &&
                SystemClock.uptimeMillis() - lastTouch[0] > FREEZE_AFTER_MS
            if (!frozen && now - lastDraw >= 1_000_000_000L / currentFps * 9 / 10) {
                lastDraw = now
                time = (now - start) / 1e9f
                wipe?.update(SystemClock.uptimeMillis())
                frames++
            }
            // Tell the display what we need (Android 15+): high while lines move, else our rate.
            if (Build.VERSION.SDK_INT >= 35) {
                val want = if (moving) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else currentFps.toFloat()
                if (want != asked) { view.requestedFrameRate = want; asked = want }
            }
            if (now - windowStart >= 1_000_000_000L) {
                fps = frames; frames = 0; windowStart = now
            }
            // Frozen: check back a few times a second instead of every screen refresh.
            if (frozen) delay(250)
        }
    }

    // ---- Gestures ----
    // A tap shows/hides the controls. Only while browsing (after swiping the
    // lyrics up/down) does tapping a line jump the song to it, so a quick tap
    // for the controls never seeks by accident.
    fun onTap(at: Offset) {
        if (dream) return
        if (showControls) { showControls = false; return }
        if (showTuning) { showTuning = false; return }
        val s = sheet
        val sc = currentScript
        val times = sc.times
        val browsing = abs(browse) > 0.05f || browseReturn?.isActive == true
        if (browsing && s != null && times != null && !sc.loop && player.track != null) {
            val shown = shownPos(s)
            val i = s.lineAt(shown, at.y)
            if (i >= 0) {
                // Jump the song there (a touch early, so the first word is heard).
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                player.seekTo(times[i] + currentOffset - 250)
                browseReturn?.cancel()
                browse = 0f
                scope.launch { pos.snapTo(shown) }  // glide on from where the view is now
                return
            }
        }
        if (player.track != null) showControls = true
    }

    // The lyric line on the glass right now, as text (not the title card, gap dots or the demo).
    val currentLine: String? = script.lines.getOrNull(focusLine)
        ?.takeIf { !script.loop && it !is android.text.Spanned && it.toString() != GAP_DOTS }?.toString()

    fun shareLine() {
        val line = currentLine ?: return
        scope.launch {
            ShareCard.share(context, shownBackdrop, screen.width, screen.height, line, track, typeface, settings.weight)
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
                Track(star.title, star.artist, "", 0, null), typeface, settings.weight,
            )
        }
    }

    // The home-screen widget follows along (only does anything if there is one).
    LaunchedEffect(track?.key, track?.art, player.isPlaying, currentLine) {
        WidgetSync.update(context, track, player.isPlaying, currentLine, fromApp = true)
    }

    // Back closes whatever is open (activity only: the screen saver has no back).
    if (!dream) {
        androidx.activity.compose.BackHandler(syncing || showJournal || showControls || showTuning) {
            when {
                syncing -> syncJob = null
                showJournal -> showJournal = false
                showControls -> showControls = false
                else -> showTuning = false
            }
        }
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
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = ::onTap, onLongPress = { if (!dream) showTuning = !showTuning })
            }
            .pointerInput(Unit) {
                // Sideways drag wipes the glass; up/down drag scrolls the lyrics
                // (decided by the first movement, so a wipe can then go any way).
                var wiping = true
                var fresh = true
                detectDragGestures(
                    onDragStart = { fresh = true },
                    onDragEnd = {
                        if (!wiping) browseReturn = scope.launch {
                            delay(3000)
                            animate(browse, 0f, animationSpec = tween(800, easing = TRANSITION_EASING)) { v, _ ->
                                browse = v
                            }
                        }
                    },
                ) { change, delta ->
                    change.consume()
                    val s = sheet
                    val now = SystemClock.uptimeMillis()
                    lastTouch[0] = now
                    if (fresh) {
                        val sc = currentScript
                        val canBrowse = s != null && sc.times != null && !sc.loop && s.size > 1
                        wiping = !canBrowse || abs(delta.x) >= abs(delta.y)
                        if (wiping) wipe?.add(change.previousPosition.x, change.previousPosition.y, now, true)
                        else browseReturn?.cancel()
                        fresh = false
                    }
                    if (wiping) {
                        wipe?.add(change.position.x, change.position.y, now, false)
                    } else if (s != null) {
                        val step = screen.width * 0.2f  // finger travel per line
                        val shown = (pos.value + browse - delta.y / step).coerceIn(0f, (s.size - 1).toFloat())
                        browse = shown - pos.value
                    }
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { screen = it }
                // The glass. Runs every frame; everything drawn below (in drawBehind)
                // is what it looks through.
                .graphicsLayer {
                    val s = sheet
                    val noise = noiseTile
                    val patches = frostMap
                    val w = wipe
                    val bd = shownBackdrop
                    if (s == null || noise == null || patches == null || w == null || bd == null) {
                        renderEffect = null; return@graphicsLayer
                    }
                    val shader = shaderFor(level)
                    motionTick  // read so the layer updates with the springs
                    val p = shownPos(s)
                    val sc = currentScript
                    val ms = player.positionMs() - currentOffset
                    val cx = size.width / 2f

                    // Up to two lines on the glass: the one leaving and the one arriving.
                    s.glassLines(p, pair)
                    for (slot in 0..1) {
                        val i = pair[slot]
                        val ready = if (i >= 0) s.frontOrNull(i) else null
                        val line = ready ?: FrontLine.EMPTY
                        val d = if (i >= 0) s.distance(p, i) else 9f
                        val f = if (ready != null) s.frontness(d) else 0f
                        val k = s.scale(d)
                        val cy = if (i >= 0) s.centerY(i) else 0f
                        // Word highlight: how far the singing has got in this line.
                        val words = if (i >= 0) sc.words?.getOrNull(i) else null
                        val (sweepRow, sweepX) = if (words != null && ready != null && player.track != null) {
                            line.sweepAt(sungChars(words, sc.ends?.getOrNull(i), sc.lines.getOrNull(i)?.length ?: 0, ms))
                        } else 99f to 0f
                        // The word that just started swells for a moment: quick rise, soft fall.
                        var pulse = 0f
                        val wi = if (words != null && ready != null && player.isPlaying) currentWord(words, ms) else -1
                        if (wi >= 0) {
                            val since = (ms - words!![wi].ms).toFloat()
                            if (since < 700f) {
                                if (slotWord[slot] != wi || slotWordLine[slot] != i) {
                                    line.wordBox(words[wi].start, words[wi].end, wordBoxes[slot])
                                    slotWord[slot] = wi; slotWordLine[slot] = i
                                }
                                pulse = exp(-since / 170f) * smoothstep(0f, 45f, since) *
                                    0.14f * (settings.bulge / 0.3f).coerceIn(0f, 1.5f) * f
                            }
                        }
                        // Readability: measure the background behind this line.
                        if (ready != null) {
                            bd.measure(cx, cy, line.textWidth / 2f * k, line.textHeight / 2f * k, measured)
                            val inkTarget = smoothstep(0.56f, 0.70f, measured[0])
                            val plateTarget = smoothstep(0.07f, 0.18f, measured[1])
                            if (slotLine[slot] != i) {  // a different line: start from its own values
                                slotLine[slot] = i
                                slotInk[slot] = inkTarget; slotPlate[slot] = plateTarget; slotLum[slot] = measured[0]
                            } else {
                                slotInk[slot] += (inkTarget - slotInk[slot]) * 0.08f
                                slotPlate[slot] += (plateTarget - slotPlate[slot]) * 0.08f
                                slotLum[slot] += (measured[0] - slotLum[slot]) * 0.08f
                            }
                        }
                        val u = SLOT_UNIFORMS[slot]
                        shader.setInputShader(u.text, line.textShader)
                        shader.setInputShader(u.glow, line.glowShader)
                        shader.setInputShader(u.shadow, line.shadowShader)
                        shader.setFloatUniform(u.origin, cx - line.bitmap.width / 2f, cy - line.bitmap.height / 2f)
                        shader.setFloatUniform(u.size, line.bitmap.width.toFloat(), line.bitmap.height.toFloat())
                        shader.setFloatUniform(u.center, cx, cy)
                        // The dome is a bit bigger than the text so the edges curve away gently.
                        shader.setFloatUniform(u.radius, line.textWidth / 2f * 1.2f * k, line.textHeight / 2f * 1.5f * k)
                        shader.setFloatUniform(u.scale, k)
                        shader.setFloatUniform(u.bulge, settings.bulge * easeOutBack(f))
                        shader.setFloatUniform(u.alpha, f)
                        shader.setFloatUniform(u.rows, line.rowEdges)
                        shader.setFloatUniform(u.sweepRow, sweepRow)
                        shader.setFloatUniform(u.sweepX, sweepX)
                        shader.setFloatUniform(u.ink, slotInk[slot])
                        shader.setFloatUniform(u.lum, slotLum[slot])
                        shader.setFloatUniform(u.plate, slotPlate[slot])
                        shader.setFloatUniform(u.wordBox, wordBoxes[slot])
                        shader.setFloatUniform(u.wordPulse, pulse)
                    }

                    val t = tintMultiplier(tint)
                    val boost = surge.value
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("weather", settings.weather.id)
                    shader.setFloatUniform("rainAmount", (settings.intensity + boost * 0.45f).coerceAtMost(1f))
                    shader.setFloatUniform("frost", (settings.frost + boost * 0.15f).coerceAtMost(1f))
                    shader.setFloatUniform("flash", flash.value)
                    shader.setFloatUniform("grain", settings.grain)
                    shader.setFloatUniform("tilt", tilt.x, tilt.y)
                    shader.setFloatUniform("lean", tilt.lean)
                    shader.setFloatUniform("halation", settings.halation)
                    shader.setInputShader("noiseTile", noise)
                    shader.setInputShader("frostMap", patches)
                    shader.setInputShader("wipeMap", w.shader)
                    shader.setInputShader("hazeMap", bd.haze)
                    shader.setFloatUniform("focusY", s.focusY)
                    shader.setFloatUniform("haloColor", halo.red, halo.green, halo.blue)
                    shader.setFloatUniform("tintColor", t[0], t[1], t[2])
                    shader.setFloatUniform("iceColor", ice.red, ice.green, ice.blue)
                    shader.setFloatUniform("textColor", textColor.red, textColor.green, textColor.blue)
                    shader.setFloatUniform("inkColor", deepInk.red, deepInk.green, deepInk.blue)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "sharp").asComposeRenderEffect()
                }
                // Behind the glass: the background (drifting slowly) and the lines that aren't current.
                .drawBehind {
                    val t = time  // redraw with the glass (the colour field drifts)
                    motionTick    // and while lines move
                    drawIntoCanvas { c ->
                        val nc = c.nativeCanvas
                        previousBackdrop?.draw(nc, size.width, size.height, t, 1f)
                        shownBackdrop?.draw(nc, size.width, size.height, t, backdropFade.value)
                        val s = sheet ?: return@drawIntoCanvas
                        s.drawBehind(nc, shownPos(s), inkAt)
                    }
                }
        )

        val overlay = syncing || showJournal
        val dockVisible = track != null && !showControls && !showTuning && !overlay && !dream

        // Small status note ("No lyrics found"), out of the way at the bottom.
        AnimatedVisibility(
            script.status != null && player.hasAccess && !showControls && !overlay,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(bottom = if (dockVisible) 78.dp else 28.dp),
        ) {
            Text(script.status.orEmpty(), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontFamily = uiFont)
        }

        // One-time hint about the gestures.
        LaunchedEffect(settings.hintShown, player.hasAccess) {
            if (settings.hintShown || !player.hasAccess) return@LaunchedEffect
            delay(8000)
            settings.hintShown = true
        }
        AnimatedVisibility(
            !settings.hintShown && player.hasAccess && !showControls && !showTuning && !overlay && !dream,
            enter = fadeIn(tween(800)), exit = fadeOut(tween(800)),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 24.dp),
        ) {
            Text(
                "Tap for controls · swipe sideways to wipe the glass\n" +
                    "swipe up or down to browse, then tap a line to jump to it",
                color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        // The dock: always there while a song plays, fading back when untouched.
        AnimatedVisibility(
            dockVisible, enter = fadeIn(tween(250)), exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (track != null) Dock(
                player, track, clock = { time }, faded = !dockAwake,
                onExpand = { showControls = true },
                onSettings = { showTuning = true },
                onInteract = ::markTouch,
            )
        }

        // The full controls.
        AnimatedVisibility(
            showControls && track != null && !overlay && !dream, enter = fadeIn(tween(150)), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (track != null) ControlsPanel(
                player, track, uiFont, clock = { time }, sleep = sleep,
                onShare = ::shareLine,
                starred = currentLine != null && journal.isStarred(track.key, currentLine),
                onStar = currentLine?.let { line -> { journal.toggleStar(track, line); Unit } },
                syncLabel = if ((lyrics as? LyricsResult.Synced) != null) "Re-time lyrics" else "Sync lyrics",
                onSync = syncLines?.let { lines ->
                    {
                        showControls = false
                        syncJob = SyncJob(track, lines, (lyrics as? LyricsResult.Synced)?.mine == true, syncPublishable)
                    }
                },
                onJournal = { showControls = false; showJournal = true },
            ) { controlsTouched++ }
        }

        // Tap-to-sync editor.
        syncJob?.let { job ->
            SyncEditor(
                player, job.track, job.lines, mine = job.mine, canPublish = job.publishable,
                userDir = context.filesDir, font = uiFont,
            ) { changed ->
                syncJob = null
                if (changed) { lyricsCache.clear(); lyricsVersion++ }
            }
        }

        // The journal.
        if (showJournal) JournalScreen(journal, uiFont, onShare = ::shareStar) { showJournal = false }

        // First run: ask for access.
        AnimatedVisibility(
            !player.hasAccess && !dream, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            AccessCard(player, uiFont)
        }

        // Settings (long-press, or the dock's sliders button).
        AnimatedVisibility(
            showTuning && !overlay && !dream, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                DebugOverlay(
                    lines = {
                        listOf(
                            "$fps fps · ${screen.width}×${screen.height}",
                            "quality ${listOf("full", "lighter", "lightest")[level]}" +
                                if (settings.quality == Quality.Auto) " (auto)" else " (fixed)",
                            "headroom " + thermal.headroom.let { if (it.isFinite()) "%.2f".format(it) else "n/a" } +
                                " · battery " + thermal.batteryTemp.let { if (it.isFinite()) "%.1f°C".format(it) else "n/a" },
                            "cover ${art.width}×${art.height} ($artSource)",
                            "app ${player.source ?: "-"} · queue ${player.queueSize}",
                            "buttons: " + player.customActions.joinToString { it.name.toString() }.ifEmpty { "none" },
                        )
                    },
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
                )
                SettingsPanel(
                    settings, songKey = track?.key, testCover = testCover, onTestCover = { testCover = it },
                    onJournal = { showTuning = false; showJournal = true },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 116.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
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
