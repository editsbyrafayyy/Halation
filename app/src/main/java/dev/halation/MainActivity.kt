package dev.halation

import android.app.Activity
import android.content.Context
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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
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
 * Asks the display to run at (about) `hz`, so it can drop to a lower, cheaper
 * refresh rate when we don't need 120. A hint: the system may ignore it.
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

/** What's falling outside the glass. `id` is what the shader gets. */
private enum class Weather(val id: Float, val label: String) {
    Rain(0f, "Rain"), Snow(1f, "Snow"), Mist(2f, "Mist"), None(3f, "None"),
}

/** A ready-made look: one tap sets the weather and glass together. */
private class Preset(
    val name: String,
    val weather: Weather,
    val intensity: Float,
    val frost: Float,
    val lightning: Boolean,
)

private val PRESETS = listOf(
    Preset("Rain", Weather.Rain, 0.7f, 0.75f, false),
    Preset("Drizzle", Weather.Rain, 0.35f, 0.6f, false),
    Preset("Storm", Weather.Rain, 1f, 0.7f, true),
    Preset("Misted", Weather.Mist, 0.6f, 0.9f, false),
    Preset("Snowfall", Weather.Snow, 0.6f, 0.8f, false),
    Preset("Clear", Weather.None, 0f, 0f, false),
)

/** Uniform names for the two lyric slots on the glass ("lyric", "lyric2", ...). */
private class SlotUniforms(n: String) {
    val text = "lyric$n"; val glow = "lyricGlow$n"; val shadow = "lyricShadow$n"
    val origin = "lyricOrigin$n"; val size = "lyricSize$n"; val center = "lyricCenter$n"
    val radius = "lyricRadius$n"; val scale = "lyricScale$n"; val bulge = "bulge$n"; val alpha = "lyricAlpha$n"
    val rows = "rowEdges$n"; val sweepRow = "sweepRow$n"; val sweepX = "sweepX$n"
}
private val SLOT_UNIFORMS = arrayOf(SlotUniforms(""), SlotUniforms("2"))

/** Line transition length, and how early to start it so the line lands as it's sung. */
private const val TRANSITION_MS = 900
// With this easing the line is fully on the glass ~64% of the way through.
private const val LEAD_MS = 575L
private val TRANSITION_EASING = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

@Composable
fun HalationScreen(agsl: String, fallbackCover: Bitmap, typeface: Typeface) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val player = remember { NowPlaying(context.applicationContext) }
    LifecycleResumeEffect(player) {
        player.refresh()  // also picks up access granted in Settings
        onPauseOrDispose { }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    val shader = remember { RuntimeShader(agsl) }
    val pair = remember { IntArray(2) }
    val uiFont = remember { FontFamily(typeface) }

    // ---- Settings (long-press), saved between launches ----
    val prefs = remember { context.getSharedPreferences("halation", Context.MODE_PRIVATE) }
    var weather by remember {
        mutableStateOf(Weather.entries.getOrElse(prefs.getInt("weather", 0)) { Weather.Rain })
    }
    var intensity by remember { mutableFloatStateOf(prefs.getFloat("rain", 0.7f)) }
    var frost by remember { mutableFloatStateOf(prefs.getFloat("frost", 0.75f)) }
    var lightning by remember { mutableStateOf(prefs.getBoolean("lightning", false)) }
    var bulge by remember { mutableFloatStateOf(prefs.getFloat("bulge", 0.3f)) }
    var grain by remember { mutableFloatStateOf(prefs.getFloat("grain", 0.5f)) }
    var syncOffset by remember { mutableIntStateOf(prefs.getInt("syncOffset", 0)) }  // + = lyrics later
    var weight by remember { mutableIntStateOf(prefs.getInt("weight", 700)) }
    var weightDraft by remember { mutableFloatStateOf(weight.toFloat()) }
    var smooth by remember { mutableStateOf(prefs.getBoolean("smooth", false)) }      // 120 fps
    var keepAwake by remember { mutableStateOf(prefs.getBoolean("keepAwake", true)) }
    LaunchedEffect(weather, intensity, frost, lightning, bulge, grain, syncOffset, weight, smooth, keepAwake) {
        delay(500)
        prefs.edit()
            .putInt("weather", weather.ordinal).putFloat("rain", intensity).putFloat("frost", frost)
            .putBoolean("lightning", lightning).putFloat("bulge", bulge).putFloat("grain", grain)
            .putInt("syncOffset", syncOffset).putInt("weight", weight)
            .putBoolean("smooth", smooth).putBoolean("keepAwake", keepAwake)
            .apply()
    }

    // Keep the screen awake while music plays (if wanted).
    LaunchedEffect(player.isPlaying, keepAwake) { view.keepScreenOn = keepAwake && player.isPlaying }

    // Frame rate. The glass is redrawn only this often (a full-screen shader is
    // the app's main battery cost): 60, or 120 in Smooth mode, and 30 while the
    // music is paused. Moving lyrics still animate at the display's full rate.
    val targetFps = when {
        !player.isPlaying -> 30
        smooth -> 120
        else -> 60
    }
    // Smooth asks the display for 120 Hz. Otherwise no request: the display
    // runs slower while the glass redraws at 60 and speeds up for moving lyrics.
    LaunchedEffect(smooth) { (context as? Activity)?.preferRefreshRate(if (smooth) 120f else null) }

    var showTuning by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(false) }
    var controlsTouched by remember { mutableIntStateOf(0) }
    LaunchedEffect(showControls, controlsTouched) { if (showControls) { delay(5000); showControls = false } }

    val track = player.track

    // ---- Lyrics for the current song (cached per song; network failures retry next time) ----
    val lyricsCache = remember { mutableMapOf<String, LyricsResult>() }
    val lyrics by produceState<LyricsResult?>(null, track?.key) {
        value = null
        val t = track ?: return@produceState
        value = lyricsCache[t.key]
            ?: LrcLib.find(t).also { if (it != LyricsResult.Failed) lyricsCache[t.key] = it }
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
                    Script(lines, t.times, false, null, t.words, t.ends)
                }
                is LyricsResult.Plain -> Script(
                    r.lines, evenly(r.lines.size, track.durationMs), false, "Lyrics aren't synced for this song",
                )
                LyricsResult.Instrumental -> Script(heading, null, false, "Instrumental")
                LyricsResult.NotLatin -> Script(heading, null, false, "No English lyrics for this song")
                LyricsResult.NotFound -> Script(heading, null, false, "No lyrics found")
                LyricsResult.Failed -> Script(heading, null, false, "Couldn't reach the lyrics service")
            }
        }
    }
    val currentScript by rememberUpdatedState(script)

    // ---- Layout and textures: per screen size (and script/weight), off the main thread ----
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val sheet by produceState<LyricSheet?>(null, screen, script, weight) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            LyricSheet(script.lines, screen.width, screen.height, typeface, weight, script.loop)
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

    // ---- Covers: the song's art (or the fallback), crossfading on change ----
    val art = track?.art ?: fallbackCover
    var cover by remember { mutableStateOf<ImageBitmap>(fallbackCover.asImageBitmap()) }
    var previousCover by remember { mutableStateOf(cover) }
    val coverFade = remember { Animatable(1f) }
    LaunchedEffect(art) {
        previousCover = cover
        cover = art.asImageBitmap()
        coverFade.snapTo(0f)
        coverFade.animateTo(1f, tween(1400))
    }
    val fallbackGrade = remember { Grade.of(fallbackCover) }
    val grade by produceState(fallbackGrade, art) { value = withContext(Dispatchers.Default) { Grade.of(art) } }
    val colorAnim = tween<Color>(1400)
    val halo by animateColorAsState(grade.halo, colorAnim, label = "halo")
    val tint by animateColorAsState(grade.tint, colorAnim, label = "tint")
    val ice by animateColorAsState(grade.ice, colorAnim, label = "ice")
    val textColor by animateColorAsState(grade.text, colorAnim, label = "text")
    // On a bright cover the lyrics turn dark instead of white (both the line on
    // the glass and the ones behind it), so they read without a dark outline.
    val floatAnim = tween<Float>(1400)
    val inkMix by animateFloatAsState(smoothstep(0.55f, 0.75f, grade.bright), floatAnim, label = "inkMix")
    val backBright by animateFloatAsState(grade.bright, floatAnim, label = "bright")
    val deepInk by animateColorAsState(grade.ink, colorAnim, label = "deepInk")
    val ink by animateColorAsState(
        lerp(Color.White, grade.ink, smoothstep(0.55f, 0.75f, grade.bright)), colorAnim, label = "ink",
    )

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
    LaunchedEffect(lightning, weather) {
        flash.snapTo(0f)
        if (!lightning || weather != Weather.Rain) return@LaunchedEffect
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
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(1f / 30f)
            last = now
            // Advancing the clock is what redraws the glass; skip frames to hit
            // the target rate (with some slack so 60 on a 60 Hz display isn't halved).
            val draw = now - lastDraw >= 1_000_000_000L / currentFps * 9 / 10
            if (draw) {
                lastDraw = now
                time = (now - start) / 1e9f
                wipe?.update(SystemClock.uptimeMillis())
                frames++
            }

            val times = currentScript.times
            if (times != null && player.track != null) {
                val r = times.binarySearch(player.positionMs() + LEAD_MS - syncOffset)
                val line = (if (r >= 0) r else -r - 2).coerceAtLeast(0)
                if (line != targetLine) targetLine = line
            }

            sheet?.let { if (it.step(shownPos(it), dt)) motionTick++ }
            if (now - windowStart >= 1_000_000_000L) {
                fps = frames; frames = 0; windowStart = now
            }
        }
    }

    // ---- Gestures ----
    // A tap shows/hides the controls. Only while browsing (after swiping the
    // lyrics up/down) does tapping a line jump the song to it, so a quick tap
    // for the controls never seeks by accident.
    fun onTap(at: Offset) {
        if (showControls) { showControls = false; return }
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
                player.seekTo(times[i] + syncOffset - 250)
                browseReturn?.cancel()
                browse = 0f
                scope.launch { pos.snapTo(shown) }  // glide on from where the view is now
                return
            }
        }
        if (player.track != null) showControls = true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(onTap = ::onTap, onLongPress = { showTuning = !showTuning })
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
        Spacer(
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
                    if (s == null || noise == null || patches == null || w == null) {
                        renderEffect = null; return@graphicsLayer
                    }
                    motionTick  // read so the layer updates with the springs
                    val p = shownPos(s)
                    val sc = currentScript
                    val ms = player.positionMs() - syncOffset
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
                        shader.setFloatUniform(u.bulge, bulge * easeOutBack(f))
                        shader.setFloatUniform(u.alpha, f)
                        shader.setFloatUniform(u.rows, line.rowEdges)
                        shader.setFloatUniform(u.sweepRow, sweepRow)
                        shader.setFloatUniform(u.sweepX, sweepX)
                    }

                    val t = tintMultiplier(tint)
                    val boost = surge.value
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("weather", weather.id)
                    shader.setFloatUniform("rainAmount", (intensity + boost * 0.45f).coerceAtMost(1f))
                    shader.setFloatUniform("frost", (frost + boost * 0.15f).coerceAtMost(1f))
                    shader.setFloatUniform("flash", flash.value)
                    shader.setFloatUniform("grain", grain)
                    shader.setFloatUniform("tilt", tilt.x, tilt.y)
                    shader.setInputShader("noiseTile", noise)
                    shader.setInputShader("frostMap", patches)
                    shader.setInputShader("wipeMap", w.shader)
                    shader.setFloatUniform("focusY", s.focusY)
                    shader.setFloatUniform("haloColor", halo.red, halo.green, halo.blue)
                    shader.setFloatUniform("tintColor", t[0], t[1], t[2])
                    shader.setFloatUniform("iceColor", ice.red, ice.green, ice.blue)
                    shader.setFloatUniform("textColor", textColor.red, textColor.green, textColor.blue)
                    shader.setFloatUniform("inkColor", deepInk.red, deepInk.green, deepInk.blue)
                    shader.setFloatUniform("inkMix", inkMix)
                    shader.setFloatUniform("backBright", backBright)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "sharp").asComposeRenderEffect()
                }
                // Behind the glass: cover(s) and the lines that aren't current.
                // Redrawn only when they move (transitions, cover fades), not every frame.
                .drawBehind {
                    drawCover(previousCover, 1f)
                    drawCover(cover, coverFade.value)
                    motionTick  // read so this redraws while lines move
                    val s = sheet ?: return@drawBehind
                    val argb = ink.toArgb()
                    drawIntoCanvas { s.drawBehind(it.nativeCanvas, shownPos(s), argb) }
                }
        )

        // Small status note ("No lyrics found"), out of the way at the bottom.
        AnimatedVisibility(
            script.status != null && player.hasAccess && !showControls,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp),
        ) {
            Text(script.status.orEmpty(), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontFamily = uiFont)
        }

        // One-time hint about the gestures.
        var showHint by remember { mutableStateOf(!prefs.getBoolean("hintShown", false)) }
        LaunchedEffect(showHint, player.hasAccess) {
            if (!showHint || !player.hasAccess) return@LaunchedEffect
            delay(7000)
            showHint = false
            prefs.edit().putBoolean("hintShown", true).apply()
        }
        AnimatedVisibility(
            showHint && player.hasAccess && !showControls && !showTuning,
            enter = fadeIn(tween(800)), exit = fadeOut(tween(800)),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 24.dp),
        ) {
            Text(
                "Tap for controls · swipe sideways to wipe the glass\n" +
                    "swipe up or down to browse, then tap a line to jump to it · hold for settings",
                color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        // Transport controls (tap to show).
        AnimatedVisibility(
            showControls && track != null, enter = fadeIn(tween(150)), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (track != null) Controls(player, track, uiFont, frameTime = { time }) { controlsTouched++ }
        }

        // First run: ask for access.
        AnimatedVisibility(
            !player.hasAccess, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            AccessCard(player, uiFont)
        }

        // Settings (long-press).
        AnimatedVisibility(
            showTuning, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            var more by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
                DebugOverlay(fps, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp))
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Label("Look")
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (p in PRESETS) {
                            val on = weather == p.weather && abs(intensity - p.intensity) < 0.01f &&
                                abs(frost - p.frost) < 0.01f && lightning == p.lightning
                            Chip(p.name, on) {
                                weather = p.weather; intensity = p.intensity; frost = p.frost; lightning = p.lightning
                            }
                        }
                    }
                    val sign = if (syncOffset > 0) "+" else ""
                    Label("Lyrics timing: $sign$syncOffset ms  (− earlier · + later)")
                    Slider(
                        value = syncOffset.toFloat(), onValueChange = { syncOffset = (it / 50f).roundToInt() * 50 },
                        valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        if (more) "Less ▴" else "More ▾",
                        color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more }.padding(vertical = 6.dp),
                    )
                    if (more) {
                        Label("Weather")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (w in Weather.entries) Chip(w.label, weather == w) { weather = w }
                            if (weather == Weather.Rain) Chip("Lightning", lightning) { lightning = !lightning }
                        }
                        Label("Amount")
                        Slider(value = intensity, onValueChange = { intensity = it }, modifier = Modifier.fillMaxWidth())
                        Label("Frost")
                        Slider(value = frost, onValueChange = { frost = it }, modifier = Modifier.fillMaxWidth())
                        Label("Bulge")
                        Slider(
                            value = bulge, onValueChange = { bulge = it }, valueRange = 0f..0.5f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Label("Film grain")
                        Slider(value = grain, onValueChange = { grain = it }, modifier = Modifier.fillMaxWidth())
                        Label("Frame rate (higher = smoother, more battery)")
                        Row(
                            Modifier.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Chip("60 fps", !smooth) { smooth = false }
                            Chip("120 fps", smooth) { smooth = true }
                            Chip("Keep screen on", keepAwake) { keepAwake = !keepAwake }
                        }
                        Label("Font weight: ${weightDraft.roundToInt()}")
                        Slider(
                            value = weightDraft, onValueChange = { weightDraft = it },
                            onValueChangeFinished = { weight = (weightDraft / 50f).roundToInt() * 50 },
                            valueRange = 300f..900f, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = if (selected) Color(0xFF0B1020) else Color.White, fontSize = 13.sp)
    }
}

/** Plain (untimed) lyrics: spread the lines evenly over the song. Rough, but it moves. */
private fun evenly(n: Int, durationMs: Long): List<Long>? =
    if (durationMs <= 0 || n == 0) null else List(n) { it * durationMs / n }

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun Controls(
    player: NowPlaying,
    track: Track,
    font: FontFamily,
    frameTime: () -> Float,
    onInteract: () -> Unit,
) {
    val duration = track.durationMs.coerceAtLeast(1)
    var scrub by remember { mutableStateOf<Float?>(null) }  // 0..1 while dragging the bar
    val position by produceState(player.positionMs(), track.key) {
        while (true) { value = player.positionMs(); delay(250) }
    }
    val shownMs = scrub?.let { (it * duration).toLong() } ?: position

    Column(
        Modifier
            .fillMaxWidth()
            // Fade from clear to dark so the controls stand out on any cover.
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.85f))
                )
            )
            // Taps anywhere on the panel stay here: they never reach the lyrics behind.
            .pointerInput(Unit) { detectTapGestures { onInteract() } }
            .navigationBarsPadding()
            .padding(start = 28.dp, end = 28.dp, top = 64.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            track.title, color = Color.White, fontSize = 17.sp, fontFamily = font,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            track.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, fontFamily = font,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        // Progress bar: tap or drag to move through the song. Redraws every frame via frameTime().
        Box(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .pointerInput(track.key) {
                    detectTapGestures { o ->
                        onInteract()
                        player.seekTo(((o.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                    }
                }
                .pointerInput(track.key) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> scrub = (o.x / size.width).coerceIn(0f, 1f); onInteract() },
                        onDragEnd = {
                            scrub?.let { player.seekTo((it * duration).toLong()) }
                            scrub = null
                        },
                        onDragCancel = { scrub = null },
                    ) { change, _ ->
                        change.consume()
                        scrub = (change.position.x / size.width).coerceIn(0f, 1f)
                        onInteract()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                frameTime()
                val p = scrub ?: (player.positionMs().toFloat() / duration).coerceIn(0f, 1f)
                val bar = (if (scrub != null) 6.dp else 4.dp).toPx()
                val top = (size.height - bar) / 2f
                val r = CornerRadius(bar / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, top), Size(size.width, bar), r)
                drawRoundRect(Color.White, Offset(0f, top), Size(size.width * p, bar), r)
                drawCircle(Color.White, (if (scrub != null) 8.dp else 5.dp).toPx(), Offset(size.width * p, size.height / 2f))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(clock(shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text("−" + clock(duration - shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
            TransportButton(Glyph.Previous, 60.dp, filled = false) { onInteract(); player.previous() }
            TransportButton(if (player.isPlaying) Glyph.Pause else Glyph.Play, 80.dp, filled = true) {
                onInteract(); player.playPause()
            }
            TransportButton(Glyph.Next, 60.dp, filled = false) { onInteract(); player.next() }
        }
    }
}

private enum class Glyph { Previous, Play, Pause, Next }

/**
 * Round transport button. Reacts the instant it's touched (shrinks + a light
 * tick), so it never feels like it's waiting on the music app.
 */
@Composable
private fun TransportButton(glyph: Glyph, diameter: Dp, filled: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(stiffness = 900f), label = "press")
    Box(
        Modifier
            .size(diameter)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.16f))
            .clickable(interactionSource = interaction, indication = null) {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (filled) Color(0xFF0B1020) else Color.White
        Canvas(Modifier.size(diameter * 0.36f)) {
            val w = size.width
            val h = size.height
            fun triangle(from: Float, to: Float) = drawPath(
                Path().apply { moveTo(from, 0f); lineTo(to, h / 2f); lineTo(from, h); close() }, ink,
            )
            when (glyph) {
                Glyph.Play -> triangle(w * 0.14f, w * 0.98f)  // nudged right: looks centred
                Glyph.Pause -> {
                    drawRect(ink, Offset(w * 0.14f, 0f), Size(w * 0.26f, h))
                    drawRect(ink, Offset(w * 0.60f, 0f), Size(w * 0.26f, h))
                }
                Glyph.Next -> {
                    triangle(0f, w * 0.78f)
                    drawRect(ink, Offset(w * 0.8f, 0f), Size(w * 0.16f, h))
                }
                Glyph.Previous -> {
                    triangle(w, w * 0.22f)
                    drawRect(ink, Offset(w * 0.04f, 0f), Size(w * 0.16f, h))
                }
            }
        }
    }
}

@Composable
private fun AccessCard(player: NowPlaying, font: FontFamily) {
    Column(
        Modifier
            .navigationBarsPadding()
            .padding(20.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(22.dp))
            .padding(22.dp)
    ) {
        Text("See what's playing", color = Color.White, fontSize = 18.sp, fontFamily = font)
        Spacer(Modifier.height(10.dp))
        Text(
            "Halation follows the song in Spotify through Android's media controls. " +
                "Android lists this as \"notification access\", but Halation only looks at the " +
                "music session. It never reads your notifications.",
            color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(16.dp))
        Pill("Allow access", strong = true) { player.openAccessSettings() }
        Spacer(Modifier.height(16.dp))
        Text(
            "Switch greyed out? Android blocks this for apps installed outside the Play Store " +
                "until you allow it: App info → ⋮ (top right) → Allow restricted settings. Then try again.",
            color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(10.dp))
        Pill("Open App info", strong = false) { player.openAppInfo() }
    }
}

@Composable
private fun Pill(label: String, strong: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (strong) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Text(label, color = if (strong) Color.Black else Color.White, fontSize = 14.sp)
    }
}

/** Draws an image filling the area, cropping the overflow (like CSS "object-fit: cover"). */
private fun DrawScope.drawCover(img: ImageBitmap, alpha: Float) {
    if (alpha <= 0f) return
    val scale = maxOf(size.width / img.width, size.height / img.height)
    val w = (img.width * scale).roundToInt()
    val h = (img.height * scale).roundToInt()
    drawImage(
        img,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
        dstSize = IntSize(w, h),
        alpha = alpha,
    )
}

@Composable
private fun DebugOverlay(fps: Int, modifier: Modifier) {
    val view = LocalView.current
    var hdr by remember { mutableStateOf("HDR: checking…") }
    LaunchedEffect(Unit) {
        while (true) {
            val d = view.display
            hdr = when {
                Build.VERSION.SDK_INT < 34 -> "HDR: needs Android 14+"
                d == null -> "HDR: no display"
                !d.isHdrSdrRatioAvailable -> "HDR headroom: not available"
                else -> "HDR headroom: %.2fx".format(d.hdrSdrRatio)
            }
            delay(1000)
        }
    }
    Text(
        "$fps fps · ${view.width}×${view.height}\n$hdr",
        color = Color.White,
        fontSize = 12.sp,
        fontFamily = FontFamily.Monospace,
        modifier = modifier.background(Color.Black.copy(alpha = 0.4f)).padding(6.dp),
    )
}
