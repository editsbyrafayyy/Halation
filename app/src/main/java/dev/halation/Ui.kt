package dev.halation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The app's ink colour on white buttons. */
val Night = Color(0xFF0B1020)

@Composable
fun Label(text: String) = Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)

@Composable
fun Hint(text: String) = Text(text, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp, lineHeight = 15.sp)

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = if (selected) Night else Color.White, fontSize = 13.sp)
    }
}

@Composable
fun Pill(label: String, strong: Boolean, onClick: () -> Unit) {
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

@Composable
fun AccessCard(player: NowPlaying, font: FontFamily) {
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

/** Small readout for checking the app's health: refreshed once a second. */
@Composable
fun DebugOverlay(lines: () -> List<String>, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    val latest by rememberUpdatedState(lines)  // the newest values, not the first ones
    LaunchedEffect(Unit) {
        while (true) { text = latest().joinToString("\n"); delay(1000) }
    }
    Text(
        text,
        color = Color.White,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFamily = FontFamily.Monospace,
        modifier = modifier.background(Color.Black.copy(alpha = 0.45f)).padding(6.dp),
    )
}

/** A drawable (e.g. one of Spotify's button icons) as a bitmap, for drawing in Compose. */
fun Drawable.toBitmap(px: Int): Bitmap {
    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    setBounds(0, 0, px, px)
    draw(Canvas(b))
    return b
}

/** A "sliders" icon (settings): three lines with knobs at different spots. */
fun DrawScope.drawSlidersIcon(color: Color) {
    val w = size.width
    val h = size.height
    val stroke = w * 0.09f
    for ((k, knob) in listOf(0.22f to 0.3f, 0.5f to 0.68f, 0.78f to 0.42f)) {
        val y = h * k
        drawLine(color, Offset(w * 0.08f, y), Offset(w * 0.92f, y), stroke, StrokeCap.Round)
        drawCircle(color, w * 0.12f, Offset(w * knob, y))
        drawCircle(Night, w * 0.055f, Offset(w * knob, y))
    }
}
