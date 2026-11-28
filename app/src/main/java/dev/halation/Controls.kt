package dev.halation

import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Always at the bottom while a song plays: settings, the song's progress as a
 * thin trickle of water, and play/pause. It fades back after a few seconds so
 * it doesn't compete with the lyrics. Tap the trickle to open the full controls.
 */
@Composable
fun Dock(
    player: NowPlaying,
    track: Track,
    clock: () -> Float,
    faded: Boolean,
    onExpand: () -> Unit,
    onSettings: () -> Unit,
    onInteract: () -> Unit,
) {
    val alpha by animateFloatAsState(if (faded) 0.38f else 1f, tween(600), label = "dock")
    val wave by animateFloatAsState(if (player.isPlaying) 1f else 0f, tween(500), label = "wave")
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(alpha)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable { onInteract(); onSettings() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) { drawSlidersIcon(Color.White) }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(44.dp)
                .pointerInput(Unit) { detectTapGestures { onInteract(); onExpand() } },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                val p = progressOf(player, track)
                drawRivulet(p, wave, clock(), dragging = false)
            }
        }
        Spacer(Modifier.width(8.dp))
        TransportButton(if (player.isPlaying) Glyph.Pause else Glyph.Play, 44.dp, filled = true) {
            onInteract(); player.playPause()
        }
    }
}

private fun progressOf(player: NowPlaying, track: Track) =
    if (track.durationMs > 0) (player.positionMs().toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f

/**
 * The song's progress as a trickle of water: the played part ripples gently
 * toward the dot while music plays (`wave` 1) and lies flat when paused (0).
 */
fun DrawScope.drawRivulet(progress: Float, wave: Float, time: Float, dragging: Boolean) {
    val w = size.width
    val mid = size.height / 2f
    val thick = (if (dragging) 5.dp else 3.dp).toPx()
    val x = w * progress
    // Unplayed: a faint flat line.
    drawLine(Color.White.copy(alpha = 0.22f), Offset(x, mid), Offset(w, mid), thick, StrokeCap.Round)
    // Played: a soft wave, calmer near both ends.
    val amp = 2.4.dp.toPx() * wave
    val length = 26.dp.toPx()
    val path = Path().apply {
        moveTo(0f, mid)
        var px = 0f
        val step = 3.dp.toPx()
        while (px < x) {
            val taper = (px / (length * 1.5f)).coerceAtMost(1f) * ((x - px) / length).coerceIn(0f, 1f)
            lineTo(px, mid + sin(px / length * 2f * PI.toFloat() - time * 3f) * amp * taper)
            px += step
        }
        lineTo(x, mid)
    }
    drawPath(path, Color.White, style = Stroke(thick, cap = StrokeCap.Round))
    drawCircle(Color.White, (if (dragging) 8.dp else 5.dp).toPx(), Offset(x, mid))
}

/** The full controls, opened from the dock (or a tap on the glass). */
@Composable
fun ControlsPanel(
    player: NowPlaying,
    track: Track,
    font: FontFamily,
    clock: () -> Float,
    sleep: SleepTimer,
    onShare: () -> Unit,
    starred: Boolean,
    /** Null when there's no lyric line to star right now. */
    onStar: (() -> Unit)?,
    syncLabel: String,
    /** Null when there are no lyrics to time. */
    onSync: (() -> Unit)?,
    onJournal: () -> Unit,
    onInteract: () -> Unit,
) {
    val duration = track.durationMs.coerceAtLeast(1)
    var scrub by remember { mutableStateOf<Float?>(null) }  // 0..1 while dragging
    val position by produceState(player.positionMs(), track.key) {
        while (true) { value = player.positionMs(); delay(250) }
    }
    val shownMs = scrub?.let { (it * duration).toLong() } ?: position
    val wave by animateFloatAsState(if (player.isPlaying && scrub == null) 1f else 0f, tween(500), label = "wave")

    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.88f))
                )
            )
            // Taps anywhere on the panel stay here: they never reach the lyrics behind.
            .pointerInput(Unit) { detectTapGestures { onInteract() } }
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            track.title, color = Color.White, fontSize = 18.sp, fontFamily = font,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            track.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, fontFamily = font,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        player.upNext?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                "Up next · $it", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(10.dp))
        // Progress: tap or drag to move through the song.
        Box(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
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
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val p = scrub ?: progressOf(player, track)
                drawRivulet(p, wave, clock(), dragging = scrub != null)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(clockText(shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text("−" + clockText(duration - shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
            TransportButton(Glyph.Previous, 60.dp, filled = false) { onInteract(); player.previous() }
            TransportButton(if (player.isPlaying) Glyph.Pause else Glyph.Play, 80.dp, filled = true) {
                onInteract(); player.playPause()
            }
            TransportButton(Glyph.Next, 60.dp, filled = false) { onInteract(); player.next() }
        }
        Spacer(Modifier.height(16.dp))
        // The music app's own extra buttons (like, shuffle, repeat...), then ours.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            for (a in player.customActions) {
                ActionButton(player, a) { onInteract(); player.sendCustomAction(a) }
            }
            val now = SystemClock.uptimeMillis()
            if (onStar != null) TextAction(if (starred) "Starred ★" else "Star line", starred) { onInteract(); onStar() }
            if (onStar != null) TextAction("Share line", false) { onInteract(); onShare() }
            TextAction(sleep.label(now), sleep.mode != SleepTimer.Mode.Off) { onInteract(); sleep.cycle() }
            if (onSync != null) TextAction(syncLabel, false) { onInteract(); onSync() }
            TextAction("Journal", false) { onInteract(); onJournal() }
        }
    }
}

fun clockText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** One of the music app's own buttons, with its own icon and a small name under it. */
@Composable
private fun ActionButton(player: NowPlaying, action: PlaybackState.CustomAction, onClick: () -> Unit) {
    val view = LocalView.current
    // Keyed on the icon too: Spotify swaps it when you like a song.
    val icon = remember(action.action, action.icon) {
        player.iconFor(action)?.toBitmap(72)?.asImageBitmap()
    }
    Column(
        Modifier
            .width(64.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) Image(icon, action.name.toString(), Modifier.size(22.dp), colorFilter = ColorFilter.tint(Color.White))
            else Text(action.name.toString().take(1), color = Color.White, fontSize = 14.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            action.name.toString(), color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** A small rounded text button in the actions row. */
@Composable
private fun TextAction(label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.padding(top = 6.dp)) { Chip(label, on, onClick) }
}

enum class Glyph { Previous, Play, Pause, Next }

/**
 * Round transport button. Reacts the instant it's touched (shrinks + a light
 * tick), so it never feels like it's waiting on the music app.
 */
@Composable
fun TransportButton(glyph: Glyph, diameter: Dp, filled: Boolean, onClick: () -> Unit) {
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
        val ink = if (filled) Night else Color.White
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
