package dev.halation

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Ask for an HDR-capable window so we can see whether the S23 gives us headroom.
        if (Build.VERSION.SDK_INT >= 34) window.colorMode = ActivityInfo.COLOR_MODE_HDR

        val agsl = resources.openRawResource(R.raw.rain).bufferedReader().use { it.readText() }
        val cover = BitmapFactory.decodeResource(resources, R.drawable.cover)
        val typeface = resources.getFont(R.font.unbounded)

        setContent { RainScreen(agsl, cover, typeface) }
    }
}

@Composable
fun RainScreen(agsl: String, cover: Bitmap, typeface: Typeface) {
    val shader = remember { RuntimeShader(agsl) }
    var time by remember { mutableFloatStateOf(0f) }
    var fps by remember { mutableIntStateOf(0) }
    var rain by remember { mutableFloatStateOf(0.7f) }
    var frost by remember { mutableFloatStateOf(0.75f) }
    var bulge by remember { mutableFloatStateOf(0.3f) }

    // Clock: ticks once per display frame. Also counts frames for the FPS readout.
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var windowStart = start
        var frames = 0
        while (true) {
            val now = withFrameNanos { it }
            time = (now - start) / 1e9f
            frames++
            if (now - windowStart >= 1_000_000_000L) {
                fps = frames; frames = 0; windowStart = now
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Spacer(
            Modifier
                .fillMaxSize()
                // Cache = things that only change when the size changes.
                // onDrawBehind = runs every frame. Reading `time` here only
                // redraws; it does not rebuild the UI.
                .drawWithCache {
                    // Build the frame at screen size, plus blurred versions.
                    val frame = Scene.render(
                        cover,
                        size.width.toInt().coerceAtLeast(1),
                        size.height.toInt().coerceAtLeast(1),
                        Scene.PLACEHOLDER_LYRICS,
                        Scene.PLACEHOLDER_CURRENT,
                        typeface,
                    )
                    val blurred = CoverBlur.blur(frame.behind)
                    val glow = CoverBlur.blur(frame.front, width = 216, radius = 4)
                    val shadowMask = CoverBlur.blur(frame.front, width = 360, radius = 2)
                    shader.setInputShader("sharp", frame.behind.centerCropShader(size))
                    shader.setInputShader("blurred", blurred.centerCropShader(size))
                    shader.setInputShader("lyric", frame.front.centerCropShader(size))
                    shader.setInputShader("lyricGlow", glow.centerCropShader(size))
                    shader.setInputShader("lyricShadow", shadowMask.centerCropShader(size))
                    // The dome is a bit bigger than the text so the edges curve away gently.
                    val b = frame.currentBounds
                    shader.setFloatUniform("lyricCenter", b.centerX(), b.centerY())
                    shader.setFloatUniform("lyricRadius", b.width() / 2f * 1.2f, b.height() / 2f * 1.5f)
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    val brush = ShaderBrush(shader)
                    onDrawBehind {
                        shader.setFloatUniform("iTime", time)
                        shader.setFloatUniform("rainAmount", rain)
                        shader.setFloatUniform("frost", frost)
                        shader.setFloatUniform("bulge", bulge)
                        drawRect(brush)
                    }
                }
        )

        DebugOverlay(fps, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp))

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp)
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
        }
    }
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

/** Scales a bitmap to fill `size` (cropping the overflow) and samples it smoothly. */
private fun Bitmap.centerCropShader(size: Size): BitmapShader {
    val scale = maxOf(size.width / width, size.height / height)
    val m = Matrix().apply {
        setScale(scale, scale)
        postTranslate((size.width - width * scale) / 2f, (size.height - height * scale) / 2f)
    }
    return BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(m)
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}
