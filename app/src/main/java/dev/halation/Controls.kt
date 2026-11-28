package dev.halation

import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Always at the bottom while a song plays: settings, the song (title and its
 * progress as a thin trickle of water), play/pause and next. It fades back
 * after a few seconds so it doesn't compete with the lyrics.
 *
 * Tap the song to open the full controls; swipe it sideways to skip
 * (left = next, right = previous).
 */
@Composable
fun Dock(
    player: NowPlaying,
    track: Track,
    font: FontFamily,
    clock: () -> Float,
    faded: Boolean,
    onExpand: () -> Unit,
    onSettings: () -> Unit,
    /** Open the queue (also: swipe the song up). */
    onQueue: () -> Unit,
    onSkip: (next: Boolean) -> Unit,
    onInteract: () -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val openQueue by rememberUpdatedState(onQueue)
    // The gesture handlers outlive a recomposition: always call the newest callbacks.
    val expand by rememberUpdatedState(onExpand)
    val skip by rememberUpdatedState(onSkip)
    val interact by rememberUpdatedState(onInteract)
    val alpha by animateFloatAsState(if (faded) 0.38f else 1f, tween(600), label = "dock")
    val wave by animateFloatAsState(if (player.isPlaying) 1f else 0f, tween(500), label = "wave")
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    // The song follows the finger when swiped; past the threshold it skips.
    val slide = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(track.key) { armed = false; slide.snapTo(0f) }

    Row(
        Modifier
            .fillMaxWidth()
            .ignoreTouchesAtFirst()  // it reappears as a panel closes: that tap mustn't press play
            .alpha(alpha)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .clickable(onClickLabel = "Settings", role = Role.Button) { onInteract(); onSettings() }
                .semantics { contentDescription = "Settings" },
            contentAlignment = Alignment.Center,
        ) {
            IconView(Icon.Sliders, size = 20.dp)
        }
        Spacer(Modifier.width(6.dp))
        Column(
            Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .pointerInput(Unit) { detectTapGestures { interact(); expand() } }
                // Screen readers: the title says what's playing; actions do what the gestures do.
                .semantics(mergeDescendants = true) {
                    onClick(label = "Show controls") { interact(); expand(); true }
                    customActions = listOf(
                        CustomAccessibilityAction("Next song") { skip(true); true },
                        CustomAccessibilityAction("Previous song") { skip(false); true },
                        CustomAccessibilityAction("Queue") { openQueue(); true },
                    )
                }
                // Swipe the song up: the queue.
                .pointerInput(Unit) {
                    var dy = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dy = 0f },
                        onDragEnd = {
                            if (dy < -threshold * 0.5f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                interact(); openQueue()
                            }
                        },
                    ) { c, d -> c.consume(); dy += d }
                }
                .pointerInput(track.key) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val v = slide.value
                            if (abs(v) >= threshold) {
                                skip(v < 0)
                                scope.launch {
                                    slide.animateTo(if (v < 0) -size.width.toFloat() else size.width.toFloat(), tween(220))
                                    delay(1500)  // still the same song? come back
                                    slide.animateTo(0f, spring(dampingRatio = 0.8f))
                                }
                            } else scope.launch { slide.animateTo(0f, spring(dampingRatio = 0.7f)) }
                            armed = false
                        },
                        onDragCancel = { scope.launch { slide.animateTo(0f) }; armed = false },
                    ) { change, dx ->
                        change.consume()
                        interact()
                        // A little resistance past the threshold.
                        val v = slide.value + dx * if (abs(slide.value) > threshold) 0.4f else 1f
                        scope.launch { slide.snapTo(v) }
                        val past = abs(v) >= threshold
                        if (past != armed) {
                            armed = past
                            if (past) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                }
                .padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.fillMaxWidth()) {
                // What a swipe will do, revealed behind the title as it moves.
                val v = slide.value
                if (abs(v) > 8f) Text(
                    if (v < 0) "Next  ›" else "‹  Previous",
                    color = Color.White.copy(alpha = (abs(v) / threshold).coerceIn(0f, 1f) * 0.6f),
                    fontSize = 12.sp, fontFamily = font,
                    modifier = Modifier.align(if (v < 0) Alignment.CenterEnd else Alignment.CenterStart),
                )
                Text(
                    listOf(track.title, track.artist).filter(String::isNotBlank).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontFamily = font,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = slide.value
                            this.alpha = 1f - (abs(slide.value) / (threshold * 2.2f)).coerceIn(0f, 1f)
                        },
                )
            }
            Spacer(Modifier.height(5.dp))
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                drawRivulet(progressOf(player, track), wave, clock(), dragging = false)
            }
        }
        Spacer(Modifier.width(6.dp))
        TransportButton(if (player.isPlaying) Glyph.Pause else Glyph.Play, 48.dp, filled = true) {
            onInteract(); player.playPause()
        }
        Spacer(Modifier.width(8.dp))
        TransportButton(Glyph.Next, 44.dp, filled = false) { onInteract(); onSkip(true) }
        // The queue, right under the thumb (only when the music app shares one).
        if (player.queueSize > 1) {
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .clickable(onClickLabel = "Queue", role = Role.Button) { onInteract(); onQueue() }
                    .semantics { contentDescription = "Queue" },
                contentAlignment = Alignment.Center,
            ) { IconView(Icon.Queue, size = 20.dp) }
        }
    }
}

private fun progressOf(player: NowPlaying, track: Track) =
    if (track.durationMs > 0) (player.positionMs().toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f

/**
 * The song's progress as a trickle of water: the played part ripples gently
 * toward the dot while music plays (`wave` 1) and lies flat when paused (0).
 * `ghost`: where the song is really at while scrubbing (a faint dot).
 */
fun DrawScope.drawRivulet(progress: Float, wave: Float, time: Float, dragging: Boolean, ghost: Float? = null) {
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
    if (ghost != null) drawCircle(Color.White.copy(alpha = 0.45f), 4.dp.toPx(), Offset(w * ghost, mid))
    drawCircle(Color.White, (if (dragging) 8.dp else 5.dp).toPx(), Offset(x, mid))
}

/**
 * The full controls, opened from the dock. Kept calm: the song, its
 * progress, the three transport buttons and one row of icons; everything
 * else is under ⋯.
 *
 * Seeking is drag-only (a stray tap on the bar does nothing): drag the dot,
 * and it moves when you let go. Slide back to where it started to cancel.
 */
@Composable
fun ControlsPanel(
    player: NowPlaying,
    track: Track,
    font: FontFamily,
    clock: () -> Float,
    sleep: SleepTimer,
    /** The lyric line sung at a time, for the preview while scrubbing. */
    lineAt: (Long) -> String?,
    starred: Boolean,
    /** Null when there's no lyric line on the glass to star or share. */
    onStar: (() -> Unit)?,
    onShare: (() -> Unit)?,
    syncLabel: String,
    /** Null when there are no lyrics to time. */
    onSync: (() -> Unit)?,
    /** This song's timing (ms, + = later), and nudging it; null when the lyrics aren't timed. */
    offsetMs: Int?,
    onNudge: (Int) -> Unit,
    onJournal: () -> Unit,
    onSettings: () -> Unit,
    /** The whole song's lyrics on one page; null when there are none. */
    onAllLyrics: (() -> Unit)?,
    /** Pick another version of the lyrics, or search. */
    onWrongLyrics: () -> Unit,
    onQueue: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkip: (next: Boolean) -> Unit,
    onInteract: () -> Unit,
) {
    val view = LocalView.current
    val seek by rememberUpdatedState(onSeek)
    val interact by rememberUpdatedState(onInteract)
    val duration = track.durationMs.coerceAtLeast(1)
    var scrub by remember { mutableStateOf<Float?>(null) }   // 0..1 while dragging
    var scrubFrom by remember { mutableStateOf(0f) }        // where the drag started
    var more by remember { mutableStateOf(false) }
    val position by produceState(player.positionMs(), track.key) {
        while (true) { value = player.positionMs(); delay(250) }
    }
    val shownMs = scrub?.let { (it * duration).toLong() } ?: position
    val wave by animateFloatAsState(if (player.isPlaying && scrub == null) 1f else 0f, tween(500), label = "wave")
    val cancelZone = with(LocalDensity.current) { 14.dp.toPx() }
    var barWidth by remember { mutableStateOf(1f) }
    val cancelling = scrub?.let { abs(it - scrubFrom) * barWidth < cancelZone } == true

    Column(
        Modifier
            .fillMaxWidth()
            .ignoreTouchesAtFirst()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.88f))
                )
            )
            // Taps anywhere on the panel stay here: they never reach the lyrics behind.
            .pointerInput(Unit) { detectTapGestures { onInteract() } }
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 18.dp),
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
        // Up next, or while scrubbing, the line you'd land on.
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
            val preview = scrub?.let { lineAt((it * duration).toLong()) }
            when {
                scrub != null && cancelling -> Text("Let go here to cancel", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                preview != null -> Text(
                    "“$preview”", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontStyle = FontStyle.Italic,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Tap it for the whole queue.
                scrub == null && player.upNext != null -> Text(
                    "Up next · ${player.upNext}  ›", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClickLabel = "Show the queue") { onInteract(); onQueue() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        // Progress: drag to move through the song (lands when you let go).
        Box(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .pointerInput(track.key) {
                    barWidth = size.width.toFloat()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            // The dot moves from where it is: starting the drag anywhere never jumps.
                            val now = (player.positionMs().toFloat() / duration).coerceIn(0f, 1f)
                            scrubFrom = now
                            scrub = now
                            interact()
                        },
                        onDragEnd = {
                            val s = scrub
                            if (s != null && abs(s - scrubFrom) * size.width >= cancelZone) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                seek((s * duration).toLong())
                            }
                            scrub = null
                        },
                        onDragCancel = { scrub = null },
                    ) { change, dx ->
                        change.consume()
                        scrub = ((scrub ?: scrubFrom) + dx / size.width).coerceIn(0f, 1f)
                        interact()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val p = scrub ?: progressOf(player, track)
                drawRivulet(p, wave, clock(), dragging = scrub != null, ghost = if (scrub != null) scrubFrom else null)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(clockText(shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text("−" + clockText(duration - shownMs), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            TransportButton(Glyph.Previous, 60.dp, filled = false) { onInteract(); onSkip(false) }
            TransportButton(if (player.isPlaying) Glyph.Pause else Glyph.Play, 80.dp, filled = true) {
                onInteract(); player.playPause()
            }
            TransportButton(Glyph.Next, 60.dp, filled = false) { onInteract(); onSkip(true) }
        }
        Spacer(Modifier.height(18.dp))
        // One row: the music app's own buttons (like, shuffle...), then ours, then ⋯.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            for (a in player.customActions) {
                ActionButton(player, a) { onInteract(); player.sendCustomAction(a) }
            }
            IconAction(Icon.Queue, "Queue") { onInteract(); onQueue() }
            if (onStar != null) IconAction(if (starred) Icon.StarFilled else Icon.Star, if (starred) "Starred" else "Star line", on = starred) {
                onInteract(); onStar()
            }
            if (onShare != null) IconAction(Icon.Share, "Share line") { onInteract(); onShare() }
            IconAction(Icon.More, if (more) "Less" else "More", on = more) { onInteract(); more = !more }
        }
        AnimatedVisibility(more, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(10.dp))
                if (offsetMs != null) {
                    TimingNudge(offsetMs) { onInteract(); onNudge(it) }
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val now = SystemClock.uptimeMillis()
                    IconChip(Icon.Moon, sleep.label(now), sleep.mode != SleepTimer.Mode.Off) { onInteract(); sleep.cycle() }
                    if (onAllLyrics != null) IconChip(Icon.Lines, "All lyrics", false) { onInteract(); onAllLyrics() }
                    IconChip(Icon.Search, "Wrong lyrics?", false) { onInteract(); onWrongLyrics() }
                    if (onSync != null) IconChip(Icon.Sync, syncLabel, false) { onInteract(); onSync() }
                    IconChip(Icon.Book, "Journal", false) { onInteract(); onJournal() }
                    IconChip(Icon.Sliders, "Settings", false) { onInteract(); onSettings() }
                }
            }
        }
    }
}

/** Lyrics a little early or late? Nudge this song's timing in tenths of a second. */
@Composable
fun TimingNudge(offsetMs: Int, onNudge: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Chip("‹ Earlier", false) { onNudge(-100) }
        val s = "%+.1f s".format(offsetMs / 1000f).replace("+0.0", "0.0")
        Text(
            if (offsetMs == 0) "Lyrics timing" else s,
            color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp,
            modifier = Modifier.width(92.dp), textAlign = TextAlign.Center,
        )
        Chip("Later ›", false) { onNudge(100) }
    }
}

fun clockText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** One of the music app's own buttons, with its own icon and a small name under it. */
@Composable
private fun ActionButton(player: NowPlaying, action: PlaybackState.CustomAction, onClick: () -> Unit) {
    // Keyed on the icon too: Spotify swaps it when you like a song.
    val icon = remember(action.action, action.icon) {
        player.iconFor(action)?.toBitmap(72)?.asImageBitmap()
    }
    IconActionFrame(action.name.toString(), on = false, onClick = onClick) {
        if (icon != null) Image(icon, action.name.toString(), Modifier.size(22.dp), colorFilter = ColorFilter.tint(Color.White))
        else Text(action.name.toString().take(1), color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun IconAction(icon: Icon, label: String, on: Boolean = false, onClick: () -> Unit) =
    IconActionFrame(label, on, onClick) { IconView(icon, if (on) Night else Color.White, 20.dp) }

/** A round icon with a small name under it. */
@Composable
private fun IconActionFrame(label: String, on: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val view = LocalView.current
    Column(
        Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) { icon() }
        Spacer(Modifier.height(5.dp))
        Text(
            label, color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** A rounded button with a small icon and a label (the ⋯ row). */
@Composable
private fun IconChip(icon: Icon, label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconView(icon, if (on) Night else Color.White, 15.dp)
        Spacer(Modifier.width(7.dp))
        Text(label, color = if (on) Night else Color.White, fontSize = 13.sp)
    }
}

/** `label`: what a screen reader says for the button. */
enum class Glyph(val label: String) { Previous("Previous song"), Play("Play"), Pause("Pause"), Next("Next song") }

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
            .clickable(interactionSource = interaction, indication = null, onClickLabel = glyph.label, role = Role.Button) {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick()
            }
            .semantics { contentDescription = glyph.label },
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
