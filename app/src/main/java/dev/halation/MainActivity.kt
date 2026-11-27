package dev.halation

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Ask for an HDR-capable window so we can see whether the S23 gives us headroom.
        if (Build.VERSION.SDK_INT >= 34) window.colorMode = ActivityInfo.COLOR_MODE_HDR

        val agsl = resources.openRawResource(R.raw.rain).bufferedReader().use { it.readText() }
        val covers = listOf(R.drawable.cover_night, R.drawable.cover_amber, R.drawable.cover_neon)
            .map { BitmapFactory.decodeResource(resources, it) }
        val typeface = resources.getFont(R.font.unbounded)

        setContent { HalationScreen(agsl, covers, typeface) }
    }
}

@Composable
fun HalationScreen(agsl: String, covers: List<Bitmap>, typeface: Typeface) {
    val shader = remember { RuntimeShader(agsl) }
    val images = remember { covers.map { it.asImageBitmap() } }
    val grades = remember { covers.map { Grade.of(it) } }
    val scope = rememberCoroutineScope()

    // Tuning (long-press to show the controls).
    var rain by remember { mutableFloatStateOf(0.7f) }
    var frost by remember { mutableFloatStateOf(0.75f) }
    var bulge by remember { mutableFloatStateOf(0.3f) }
    var showControls by remember { mutableStateOf(false) }

    // Clock: ticks once per display frame. Also counts frames for the FPS readout.
    var time by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(0) }

    // Covers: tap to switch. The new one fades in over the old.
    var cover by remember { mutableIntStateOf(0) }
    var previousCover by remember { mutableIntStateOf(0) }
    val coverFade = remember { Animatable(1f) }
    val colorAnim = tween<Color>(1400)
    val halo by animateColorAsState(grades[cover].halo, colorAnim, label = "halo")
    val tint by animateColorAsState(grades[cover].tint, colorAnim, label = "tint")
    val ice by animateColorAsState(grades[cover].ice, colorAnim, label = "ice")

    val tilt by rememberTilt()

    // Lyrics are laid out once per screen size, off the main thread.
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val sheet by produceState<LyricSheet?>(null, screen) {
        if (screen.width > 0) value = withContext(Dispatchers.Default) {
            LyricSheet(PLACEHOLDER_LYRICS, screen.width, screen.height, typeface)
        }
    }

    // Placeholder timing: advance a line every few seconds, looping forever.
    val pos = remember { Animatable(0f) }
    LaunchedEffect(sheet) {
        if (sheet == null) return@LaunchedEffect
        while (true) {
            delay(3800)
            pos.animateTo(pos.value.roundToInt() + 1f, tween(1500, easing = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)))
        }
    }

    // Frame loop: clock, FPS, and the per-line springs. `motionTick` changes only
    // while lines are moving, so the layer behind the glass redraws only then.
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
                    onTap = {
                        previousCover = cover
                        cover = (cover + 1) % covers.size
                        scope.launch { coverFade.snapTo(0f); coverFade.animateTo(1f, tween(1400)) }
                    },
                    onLongPress = { showControls = !showControls },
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
                    if (s == null) { renderEffect = null; return@graphicsLayer }
                    motionTick  // read so the layer updates with the springs
                    val p = pos.value
                    val i = s.frontIndex(p)
                    val line = s.front[i]
                    val d = s.distance(p, i)
                    val f = s.frontness(d)
                    val k = s.scale(d)
                    val cx = size.width / 2f
                    val cy = s.centerY(i)
                    val t = tintMultiplier(tint)

                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("rainAmount", rain)
                    shader.setFloatUniform("frost", frost)
                    shader.setFloatUniform("tilt", tilt.x, tilt.y)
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
                    shader.setFloatUniform("haloColor", halo.red, halo.green, halo.blue)
                    shader.setFloatUniform("tintColor", t[0], t[1], t[2])
                    shader.setFloatUniform("iceColor", ice.red, ice.green, ice.blue)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "sharp").asComposeRenderEffect()
                }
                // Behind the glass: cover(s) and the lines that aren't current.
                // Redrawn only when they move (transitions, cover fades), not every frame.
                .drawBehind {
                    drawCover(images[previousCover], 1f)
                    drawCover(images[cover], coverFade.value)
                    motionTick  // read so this redraws while lines move
                    val s = sheet ?: return@drawBehind
                    drawIntoCanvas { s.drawBehind(it.nativeCanvas, pos.value) }
                }
        )

        AnimatedVisibility(
            showControls, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                DebugOverlay(fps, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp))
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text("Rain", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Slider(value = rain, onValueChange = { rain = it }, modifier = Modifier.fillMaxWidth())
                    Text("Frost", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Slider(value = frost, onValueChange = { frost = it }, modifier = Modifier.fillMaxWidth())
                    Text("Bulge", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Slider(
                        value = bulge, onValueChange = { bulge = it }, valueRange = 0f..0.5f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Tap: next cover · Long-press: hide",
                        color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp,
                    )
                }
            }
        }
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
