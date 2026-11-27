package dev.halation

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Ask for an HDR-capable window so we can see whether the S23 gives us headroom.
        if (Build.VERSION.SDK_INT >= 34) window.colorMode = ActivityInfo.COLOR_MODE_HDR

        val agsl = resources.openRawResource(R.raw.rain).bufferedReader().use { it.readText() }
        val fallbackCover = BitmapFactory.decodeResource(resources, R.drawable.cover_night)
        val typeface = resources.getFont(R.font.unbounded)

        setContent { HalationScreen(agsl, fallbackCover, typeface) }
    }
}

/**
 * What the lyric sheet shows.
 * @property times  when each line starts, in ms (null = not timed: stays on line 0, or loops)
 * @property words  per line, when each word is sung (exact or estimated); null = no highlight
 * @property ends   per line, when it finishes, if known
 * @property status a small note at the bottom ("No lyrics found"), or null
 */
private class Script(
    val lines: List<String>,
    val times: List<Long>?,
    val loop: Boolean,
    val status: String?,
    val words: List<List<Word>>? = null,
    val ends: List<Long?>? = null,
)

/** Line transition length, and how early to start it so the line lands as it's sung. */
private const val TRANSITION_MS = 900
// With this easing the line is fully on the glass ~64% of the way through.
private const val LEAD_MS = 575L
private val TRANSITION_EASING = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

@Composable
fun HalationScreen(agsl: String, fallbackCover: Bitmap, typeface: Typeface) {
    val context = LocalContext.current
    val player = remember { NowPlaying(context.applicationContext) }
    LifecycleResumeEffect(player) {
        player.refresh()  // also picks up access granted in Settings
        onPauseOrDispose { }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    val shader = remember { RuntimeShader(agsl) }
    val uiFont = remember { FontFamily(typeface) }

    // ---- Settings (long-press), saved between launches ----
    val prefs = remember { context.getSharedPreferences("halation", Context.MODE_PRIVATE) }
    var rain by remember { mutableFloatStateOf(prefs.getFloat("rain", 0.7f)) }
    var frost by remember { mutableFloatStateOf(prefs.getFloat("frost", 0.75f)) }
    var bulge by remember { mutableFloatStateOf(prefs.getFloat("bulge", 0.3f)) }
    var syncOffset by remember { mutableIntStateOf(prefs.getInt("syncOffset", 0)) }  // + = lyrics later
    var weight by remember { mutableIntStateOf(prefs.getInt("weight", 700)) }
    var weightDraft by remember { mutableFloatStateOf(weight.toFloat()) }
    LaunchedEffect(rain, frost, bulge, syncOffset, weight) {
        delay(500)
        prefs.edit().putFloat("rain", rain).putFloat("frost", frost).putFloat("bulge", bulge)
            .putInt("syncOffset", syncOffset).putInt("weight", weight).apply()
    }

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
        val heading = listOfNotNull(track?.title, track?.artist).filter(String::isNotBlank)
        when {
            track == null -> Script(
                PLACEHOLDER_LYRICS, null, loop = true,
                status = if (player.hasAccess) "Play something on Spotify" else null,
            )
            else -> when (val r = lyrics) {
                null -> Script(heading, null, false, "Finding lyrics…")
                is LyricsResult.Synced -> {
                    val l = r.lyrics
                    val words = l.lines.indices.map { i ->
                        l.words[i] ?: estimateWords(l.lines[i], l.times[i], l.times.getOrNull(i + 1))
                    }
                    Script(l.lines, l.times, false, null, words, l.ends)
                }
                is LyricsResult.Plain -> Script(
                    r.lines, evenly(r.lines.size, track.durationMs), false, "Lyrics aren't synced for this song",
                )
                LyricsResult.Instrumental -> Script(listOf(track.title, "instrumental"), null, false, null)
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

    // Render the images of the lines around the current one.
    LaunchedEffect(sheet, targetLine) {
        val s = sheet ?: return@LaunchedEffect
        val t = targetLine
        withContext(Dispatchers.Default) {
            // Nearest first: the current line and the next matter most.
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

    val tilt by rememberTilt()

    // ---- Frame loop: clock, FPS, springs, and following the song position ----
    var time by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(0) }
    var motionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var last = start
        var windowStart = start
        var frames = 0
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(1f / 30f)
            last = now
            time = (now - start) / 1e9f

            val times = currentScript.times
            if (times != null && player.track != null) {
                val r = times.binarySearch(player.positionMs() + LEAD_MS - syncOffset)
                val line = (if (r >= 0) r else -r - 2).coerceAtLeast(0)
                if (line != targetLine) targetLine = line
            }

            if (sheet?.step(pos.value, dt) == true) motionTick++
            frames++
            if (now - windowStart >= 1_000_000_000L) {
                fps = frames; frames = 0; windowStart = now
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (player.track != null) showControls = !showControls },
                    onLongPress = { showTuning = !showTuning },
                )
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
                    if (s == null || noise == null || patches == null) { renderEffect = null; return@graphicsLayer }
                    motionTick  // read so the layer updates with the springs
                    val p = pos.value
                    val i = s.frontIndex(p)
                    val ready = s.frontOrNull(i)
                    val line = ready ?: FrontLine.EMPTY
                    val d = s.distance(p, i)
                    val f = if (ready != null) s.frontness(d) else 0f
                    val k = s.scale(d)
                    val cx = size.width / 2f
                    val cy = s.centerY(i)
                    val t = tintMultiplier(tint)

                    // Word highlight: how far the singing has got in the line on the glass.
                    val sc = currentScript
                    val words = sc.words?.getOrNull(i)
                    val (sweepRow, sweepX) = if (words != null && ready != null && player.track != null) {
                        val ms = player.positionMs() - syncOffset
                        line.sweepAt(sungChars(words, sc.ends?.getOrNull(i), sc.lines.getOrNull(i)?.length ?: 0, ms))
                    } else 99f to 0f

                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("rainAmount", rain)
                    shader.setFloatUniform("frost", frost)
                    shader.setFloatUniform("tilt", tilt.x, tilt.y)
                    shader.setInputShader("noiseTile", noise)
                    shader.setInputShader("frostMap", patches)
                    shader.setInputShader("lyric", line.textShader)
                    shader.setInputShader("lyricGlow", line.glowShader)
                    shader.setInputShader("lyricShadow", line.shadowShader)
                    shader.setFloatUniform("lyricOrigin", cx - line.bitmap.width / 2f, cy - line.bitmap.height / 2f)
                    shader.setFloatUniform("lyricCenter", cx, cy)
                    // The dome is a bit bigger than the text so the edges curve away gently.
                    shader.setFloatUniform("lyricRadius", line.textWidth / 2f * 1.2f * k, line.textHeight / 2f * 1.5f * k)
                    shader.setFloatUniform("lyricScale", k)
                    shader.setFloatUniform("focusY", s.focusY)
                    shader.setFloatUniform("bulge", bulge * easeOutBack(f))
                    shader.setFloatUniform("lyricAlpha", f)
                    shader.setFloatUniform("rowEdges", line.rowEdges)
                    shader.setFloatUniform("sweepRow", sweepRow)
                    shader.setFloatUniform("sweepX", sweepX)
                    shader.setFloatUniform("haloColor", halo.red, halo.green, halo.blue)
                    shader.setFloatUniform("tintColor", t[0], t[1], t[2])
                    shader.setFloatUniform("iceColor", ice.red, ice.green, ice.blue)
                    shader.setFloatUniform("textColor", textColor.red, textColor.green, textColor.blue)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "sharp").asComposeRenderEffect()
                }
                // Behind the glass: cover(s) and the lines that aren't current.
                // Redrawn only when they move (transitions, cover fades), not every frame.
                .drawBehind {
                    drawCover(previousCover, 1f)
                    drawCover(cover, coverFade.value)
                    motionTick  // read so this redraws while lines move
                    val s = sheet ?: return@drawBehind
                    drawIntoCanvas { s.drawBehind(it.nativeCanvas, pos.value) }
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

        // Tuning (long-press).
        AnimatedVisibility(
            showTuning, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                DebugOverlay(fps, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp))
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    val sign = if (syncOffset > 0) "+" else ""
                    Label("Lyrics timing: $sign$syncOffset ms  (− earlier · + later)")
                    Slider(
                        value = syncOffset.toFloat(), onValueChange = { syncOffset = (it / 50f).roundToInt() * 50 },
                        valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(),
                    )
                    Label("Font weight: ${weightDraft.roundToInt()}")
                    Slider(
                        value = weightDraft, onValueChange = { weightDraft = it },
                        onValueChangeFinished = { weight = (weightDraft / 50f).roundToInt() * 50 },
                        valueRange = 300f..900f, modifier = Modifier.fillMaxWidth(),
                    )
                    Label("Rain")
                    Slider(value = rain, onValueChange = { rain = it }, modifier = Modifier.fillMaxWidth())
                    Label("Frost")
                    Slider(value = frost, onValueChange = { frost = it }, modifier = Modifier.fillMaxWidth())
                    Label("Bulge")
                    Slider(
                        value = bulge, onValueChange = { bulge = it }, valueRange = 0f..0.5f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)

/** Plain (untimed) lyrics: spread the lines evenly over the song. Rough, but it moves. */
private fun evenly(n: Int, durationMs: Long): List<Long>? =
    if (durationMs <= 0 || n == 0) null else List(n) { it * durationMs / n }

@Composable
private fun Controls(
    player: NowPlaying,
    track: Track,
    font: FontFamily,
    frameTime: () -> Float,
    onInteract: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            // Fade from clear to dark so the controls stand out on any cover.
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.85f))
                )
            )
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
        Spacer(Modifier.height(18.dp))
        // Progress bar; redraws every frame via frameTime().
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            frameTime()
            val p = if (track.durationMs > 0) (player.positionMs().toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.22f), cornerRadius = r)
            drawRoundRect(Color.White, size = Size(size.width * p, size.height), cornerRadius = r)
        }
        Spacer(Modifier.height(20.dp))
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
